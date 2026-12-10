package com.dhuers.app.data.xuexitong.homework

/**
 * 作业页面解析器。
 *
 * 全部是纯函数：只吃 HTML 字符串，吐数据类，不碰网络、不碰 Context。
 * 这样页面一改版，可以拿 `/sdcard/sample_list.html` 之类真实样本离线回归，
 * 不用装 App、不用登录。
 *
 * 两个解析入口：
 *   · [parseList]   —— `mooc2/work/list` 的列表页
 *   · [parseDetail] —— `mooc-ans/mooc2/work/task` 的作答页
 */
object HomeworkParser {

    // ── 公共小工具 ────────────────────────────────────────────────

    /** 实体反转义。只处理作业页里真实会出现的那些，多了反而慢。 */
    fun text(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            }
    }

    /** 去标签取文本，顺带压空白。题干、选项显示都走它。 */
    fun htmlToText(html: String): String = text(
        html.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>|<p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " "),
    ).replace(Regex("[ \\t\\u00A0]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    /** 从 URL 的 query 里取参数，取不到返回空串。 */
    fun param(url: String, vararg names: String): String {
        val q = url.substringAfter('?', "")
        if (q.isEmpty()) return ""
        val pairs = q.split('&')
        for (name in names) {
            for (p in pairs) {
                val i = p.indexOf('=')
                if (i <= 0) continue
                if (p.substring(0, i) == name) {
                    return runCatching { java.net.URLDecoder.decode(p.substring(i + 1), "UTF-8") }
                        .getOrDefault(p.substring(i + 1))
                }
            }
        }
        return ""
    }

    /** 题型映射：`answertype{N}` 的值 → 内部枚举。规则取自作答页真实取值。 */
    fun kindOf(typeValue: String, typeName: String = ""): QuestionKind = when (typeValue.trim()) {
        "0" -> QuestionKind.SINGLE
        "1" -> QuestionKind.MULTI
        "2", "9", "10" -> QuestionKind.FILL
        "3" -> QuestionKind.JUDGE
        "4" -> if (typeName.contains("填空")) QuestionKind.FILL else QuestionKind.ESSAY
        "15", "19" -> QuestionKind.GROUP
        else -> when {
            typeName.contains("多选") -> QuestionKind.MULTI
            typeName.contains("单选") -> QuestionKind.SINGLE
            typeName.contains("判断") -> QuestionKind.JUDGE
            typeName.contains("填空") -> QuestionKind.FILL
            typeName.contains("简答") || typeName.contains("论述") ||
                typeName.contains("名词解释") || typeName.contains("计算") -> QuestionKind.ESSAY
            else -> QuestionKind.UNKNOWN
        }
    }

    // ── 列表页 ────────────────────────────────────────────────────

    private val LI_GO_TASK = Regex(
        "(?is)<li\\b([^>]*\\bgoTask\\b[^>]*)>(.*?)</li>",
    )
    private val LI_GO_TASK_LOOSE = Regex(
        "(?is)<li\\b([^>]*)>(.*?goTask.*?)</li>",
    )

    /**
     * 解析作业列表。
     *
     * @param courseName 当前课程名（列表页本身通常只写《课程名》，取不到时用它兜底）
     * @param courseId   当前课程 id，条目里没带时用它
     * @param classId    当前班级 id
     * @return 有 taskrefId 的条目；同一 taskrefId 只保留第一条（后面的通常没有 enc_task）
     */
    fun parseList(
        html: String,
        courseName: String = "",
        courseId: String = "",
        classId: String = "",
    ): List<HomeworkItem> {
        if (html.isBlank()) return emptyList()
        val matches = LI_GO_TASK.findAll(html).toList().ifEmpty {
            LI_GO_TASK_LOOSE.findAll(html).toList()
        }
        val out = LinkedHashMap<String, HomeworkItem>()

        for (m in matches) {
            val attrs = m.groupValues[1]
            val inner = m.groupValues[2]

            val dataUrl = Regex("\\bdata=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1)
                ?.let { text(it) }
                .orEmpty()

            // 状态与剩余时间
            val plain = htmlToText(inner)
            val status = findStatus(plain)
            val left = findLeft(plain)
            val course = Regex("《([^》]*)》").find(plain)?.groupValues?.get(1)?.let { text(it) }
                ?: courseName
            val name = findName(inner, plain)

            // data 属性有时只带 taskrefId，签名在 li 内部的 <a href> 上，两个都看
            val hrefUrl = Regex("href=\"([^\"]+)\"").find(inner)?.groupValues?.get(1).orEmpty()
            fun p2(vararg names: String): String = param(dataUrl, *names).ifBlank {
                param(hrefUrl, *names)
            }

            val workId = p2("taskrefId", "workId", "workRelationId")
            val encTask = p2("enc_task", "enc")
            val cpi = p2("cpi")
            val answerId = p2("answerId", "workAnswerId")
            val itemCourseId = param(dataUrl, "courseId").ifBlank { courseId }
            val itemClassId = param(dataUrl, "clazzId", "classId").ifBlank { classId }

            val done = isDoneStatus(status)
            // 口袋的判定：未交 + 没有剩余时间文案 + 状态图标是灰色 → 已经截止。
            // 「P104 4.支架」这类没有截止文案的实训任务，小程序就是靠这条判成已截止的，
            // 否则会被算进「未交」，数字永远下不来。
            val grayIcon = Regex(
                "(?i)<img[^>]*\\bsrc=[\"']?[^\"'\\s>]*-gray\\.[a-z]+",
            ).containsMatchIn(inner)
            var leftMinutes = leftMinutesOf(left)
            var closed = isClosedStatus(status) || (!done && left == "已截止")
            if (!done && leftMinutes == Int.MAX_VALUE && grayIcon) {
                leftMinutes = 0
                closed = true
            }

            val key = workId.ifBlank { "act_" + (param(dataUrl, "activeId") ?: "") }
            if (key.isBlank()) continue

            val item = HomeworkItem(
                key = key,
                name = name.ifBlank { "作业" },
                courseName = course,
                courseId = itemCourseId,
                classId = itemClassId,
                workId = workId,
                encTask = encTask,
                cpi = cpi,
                answerId = answerId,
                statusText = status,
                leftText = left,
                isDone = done,
                isClosed = closed,
                leftMinutes = leftMinutes,
                kind = if (dataUrl.contains("exam", true)) HomeworkKind.EXAM else HomeworkKind.HOMEWORK,
                href = dataUrl,
            )

            val prev = out[key]
            if (prev == null) {
                out[key] = item
            } else if (prev.encTask.isBlank() && item.encTask.isNotBlank()) {
                // 同一条作业常有两条记录，后一条才带签名：用有签名的覆盖
                out[key] = item
            }
        }
        return out.values.toList()
    }

    private fun findStatus(plain: String): String {
        val m = Regex(
            "(未提交|未交|待提交|未完成|未开始|已完成|已提交|已批阅|已批复|已通过|已评分|已打分|已交|待批阅|待评分)",
        ).find(plain)
        if (m != null) return m.groupValues[1]
        // aria-label 里常写成「作业状态：未提交 所属课程：xxx」
        val a = Regex("作业状态[：:]\\s*([^\\s，,。]{1,8})").find(plain)
        return a?.groupValues?.get(1).orEmpty()
    }

    private fun findLeft(plain: String): String {
        Regex("(剩余[^\\n]{0,16}|已过期|已结束|逾期)").find(plain)?.let { return it.value.trim() }
        Regex("(\\d{1,3}\\s*(?:天|小时|分钟|日))").find(plain)?.let { return it.value.trim() }
        return ""
    }

    private fun findName(inner: String, plain: String): String {
        Regex("(?is)<p[^>]*>(.*?)</p>").find(inner)?.let { m ->
            val t = htmlToText(m.groupValues[1]).trim()
            if (t.isNotEmpty() && t.length < 120 && !"《".equals(t.take(1))) return t
        }
        Regex("《([^》]*)》").find(plain)?.let { return text(it.groupValues[1]).trim() }
        return plain.take(40).trim()
    }

    private fun isDoneStatus(status: String): Boolean =
        Regex("已完成|已提交|已批阅|已批复|已通过|已评分|已打分|已交|待批阅|待评分").containsMatchIn(status)

    private fun isClosedStatus(status: String): Boolean =
        status.contains("已过期") || status.contains("已结束") || status.contains("逾期")

    /** 「剩余 3 天 2 小时」→ 分钟数；「已截止」→ 0；无法判断 → Int.MAX_VALUE。 */
    fun leftMinutesOf(leftText: String): Int {
        if (leftText.isBlank()) return Int.MAX_VALUE
        if (Regex("已截止|已过期|已结束|逾期").containsMatchIn(leftText)) return 0
        var total = 0.0
        var found = false
        Regex("(\\d+(?:\\.\\d+)?)\\s*(天|日|小时|时|分钟|分)").findAll(leftText).forEach { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            total += when (m.groupValues[2]) {
                "天", "日" -> n * 24 * 60
                "小时", "时" -> n * 60
                else -> n
            }
            found = true
        }
        return if (found) total.toInt() else Int.MAX_VALUE
    }

    // ── 作答页 ────────────────────────────────────────────────────

    private val QUESTION_BLOCK = Regex("(?is)<div[^>]*\\bid=\"question(\\d+)\"[^>]*>")

    /**
     * 解析作答页。
     *
     * @param pageUrl 当前页地址，用于补相对链接、也用于提交时的 Referer
     */
    fun parseDetail(html: String, pageUrl: String = ""): HomeworkDetail {
        val page = if (html.isBlank()) return HomeworkDetail(pageUrl = pageUrl) else html

        val hidden = parseHiddenPairs(page)
        val formAction = Regex("(?is)<form[^>]*\\baction=\"([^\"]*addStudentWorkNewWeb[^\"]*)\"")
            .find(page)?.groupValues?.get(1)
            ?.let { text(it) }
            .orEmpty()

        val encWork = hidden.firstOrNull { it.first == "enc_work" }?.second
            ?: param(pageUrl, "enc").ifBlank { "" }

        // ★ 两个标题分开取：
        //   rawTitle  = <title>，用来判断「这是不是只读详情页」
        //   title     = <h2 class="mark_title">，用于界面显示作业名
        //   之前混成一个，改成 mark_title 后 "作业详情" 判不出来，只读页被当成可作答。
        val rawTitle = Regex("(?is)<title[^>]*>(.*?)</title>").find(page)
            ?.groupValues?.get(1)?.let { htmlToText(it) }
            .orEmpty().removeSuffix("-学习通").trim()

        val title = Regex("(?is)<h2[^>]*class=\"[^\"]*mark_title[^\"]*\"[^>]*>(.*?)</h2>")
            .find(page)?.groupValues?.get(1)?.let { htmlToText(it) }?.takeIf { it.isNotBlank() }
            ?: rawTitle

        val hasForm = formAction.isNotBlank() || encWork.isNotBlank()
        val questions = parseQuestions(page)
        val looksDetail = rawTitle.contains("作业详情") || rawTitle.contains("查看详情") ||
            page.contains("查看模式")
        // ★ 标题写着「作业详情」就是只读页 —— 之前只在「解析不出题目」时才当只读，
        //   于是已提交的作业照样显示「进行中」和提交按钮。
        val readOnly = looksDetail || !hasForm

        return HomeworkDetail(
            pageUrl = pageUrl,
            title = title.ifBlank { "作业" },
            courseName = Regex("《([^》]*)》").find(page)?.groupValues?.get(1)?.let { text(it) }
                .orEmpty(),
            courseId = param(pageUrl, "courseId", "courseid"),
            classId = param(pageUrl, "classId", "clazzId", "clazzid"),
            cpi = param(pageUrl, "cpi"),
            workId = param(pageUrl, "workId", "taskrefId"),
            answerId = param(pageUrl, "answerId"),
            encWork = encWork,
            totalQuestionNum = hidden.firstOrNull { it.first == "totalQuestionNum" }?.second
                ?: questions.size.toString(),
            formAction = formAction,
            hiddenPairs = hidden,
            randomOptions = hidden.any {
                it.first == "randomOptions" && it.second.equals("true", true)
            },
            questions = questions,
            fullScore = Regex("满分[：:]\\s*(\\d+(?:\\.\\d+)?)").find(page)
                ?.groupValues?.get(1)?.toDoubleOrNull(),
            deadlineText = Regex("(?:截止时间|作业截止)[：:]?\\s*([^<\\n]{6,40})")
                .find(htmlToText(page))?.groupValues?.get(1)?.trim().orEmpty(),
            submitted = hasForm && Regex("已提交|已交").containsMatchIn(
                Regex("(?is)<title[^>]*>(.*?)</title>").find(page)?.groupValues?.get(1).orEmpty(),
            ) && !Regex("重新提交|修改答案").containsMatchIn(page),
            readOnly = readOnly,
            attachments = parseAttachments(page),
            upload = parseUploadTicket(page),
            faceRequired = Regex("knowledge/startface|人脸信息采集|请使用手机\\s*APP\\s*采集人脸",
                RegexOption.IGNORE_CASE).containsMatchIn(page),
            fallbackText = if (questions.isEmpty()) htmlToText(page).take(2000) else "",
        )
    }

    /** 表单里的 hidden / 已带默认值的输入，全部原样回传 —— 少一个都可能被判参数错误。 */
    fun parseHiddenPairs(html: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(32)
        Regex("(?is)<input\\b([^>]*)>").findAll(html).forEach { m ->
            val attrs = m.groupValues[1]
            val name = Regex("\\bname=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1) ?: return@forEach
            if (name.isBlank()) return@forEach
            if (Regex("\\btype\\s*=\\s*\"?(submit|button|file|radio|checkbox|reset)",
                    RegexOption.IGNORE_CASE).containsMatchIn(attrs)) return@forEach
            val value = Regex("\\bvalue=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty()
            // 同名只留第一次出现的（页面上重复 name 往往是模板残留）
            if (out.none { it.first == name }) out += name to text(value)
        }
        return out
    }

    /** 逐题解析。块以 `id="question{N}"` 切，取不到时退化成 `class="questionLi"`。 */
    fun parseQuestions(html: String): List<HomeworkQuestion> {
        val marks = QUESTION_BLOCK.findAll(html).toList()
        if (marks.isEmpty()) return parseQuestionLi(html)

        // 分组大题：`reading_answer readingItem{N}` 容器里的若干小题共享一段题干。
        // 之前这里拿题目块自身去找容器，永远匹配不到，导致分组题被平铺成独立小题。
        val groups = parseGroupContainers(html)

        val out = ArrayList<HomeworkQuestion>(marks.size)
        marks.forEachIndexed { i, m ->
            val qid = m.groupValues[1]
            val start = m.range.last + 1
            val end = if (i + 1 < marks.size) marks[i + 1].range.first else html.length
            val block = html.substring(start, end.coerceAtMost(html.length))
            val owner = groups.firstOrNull { m.range.first in it.second }
            out += parseOneBlock(
                qid = qid,
                index = i + 1,
                block = block,
                fullHtml = html,
                groupId = owner?.first.orEmpty(),
                groupStem = owner?.third.orEmpty(),
            )
        }
        return out
    }

    /**
     * 找分组容器：`(groupId, 区间, 共用题干)`。
     *
     * 容器不一定闭合得很规整，所以区间取「本容器起始 → 下一个容器起始」。
     */
    fun parseGroupContainers(html: String): List<Triple<String, IntRange, String>> {
        val re = Regex(
            "(?is)<div[^>]*class=\"[^\"]*\\breading_answer\\b[^\"]*\\breadingItem(\\d+)\\b[^\"]*\"[^>]*>",
        )
        val heads = re.findAll(html).toList()
        if (heads.isEmpty()) return emptyList()
        return heads.mapIndexed { i, m ->
            val id = "readingItem" + m.groupValues[1]
            val from = m.range.first
            val to = if (i + 1 < heads.size) heads[i + 1].range.first - 1 else html.length - 1
            val head = html.substring(m.range.last + 1, (m.range.last + 1200).coerceAtMost(html.length))
            val stem = Regex("(?is)<div[^>]*class=\"[^\"]*reader_answer_tit[^\"]*\"[^>]*>(.*?)</div>")
                .find(head)?.groupValues?.get(1)?.let { htmlToText(it).trim() } ?: ""
            Triple(id, from..to, stem)
        }
    }

    private fun parseOneBlock(
        qid: String,
        index: Int,
        block: String,
        fullHtml: String,
        groupId: String = "",
        groupStem: String = "",
    ): HomeworkQuestion {
        // 题型：优先 input[name=answertype{qid}] 的 value，其次题干里的中文题型
        val typeValue = Regex(
            "(?is)<input[^>]*\\bname=\"answertype$qid\"[^>]*\\bvalue=\"([^\"]*)\"",
        ).find(block)?.groupValues?.get(1)
            ?: Regex("(?is)<select[^>]*\\bname=\"answertype$qid\"[^>]*>.*?" +
                "<option[^>]*\\bselected[^>]*\\bvalue=\"([^\"]*)\"").find(block)
                ?.groupValues?.get(1)
            ?: ""

        val typeName = Regex(
            "(单选题|多选题|判断题|填空题|简答题|论述题|名词解释|计算题|其他题?)",
        ).find(htmlToText(block.take(600)))?.groupValues?.get(1).orEmpty()

        val kind = kindOf(typeValue, typeName)

        // 题干：优先 mark_name / colorDeep / qtContent，再退到整块前 300 字
        val stemHtml = listOf(
            "(?is)<div[^>]*class=\"[^\"]*mark_name[^\"]*\"[^>]*>(.*?)</div>",
            "(?is)<h3[^>]*class=\"[^\"]*colorDeep[^\"]*\"[^>]*>(.*?)</h3>",
            "(?is)<div[^>]*class=\"[^\"]*qtContent[^\"]*\"[^>]*>(.*?)</div>",
        ).firstNotNullOfOrNull { p -> Regex(p).find(block)?.groupValues?.get(1) }

        val stem = stemHtml?.let { htmlToText(it).trim() }?.takeIf { it.isNotEmpty() }
            ?: htmlToText(block).take(300)

        // ★ 题干里的配图（例如「按图所示拍照」的那张示意图）。
        //   之前只取纯文本，图被丢掉了 —— 界面上只剩一句话，看着像「没有题目」。
        val stemImages = Regex("<img[^>]+src=[\"']([^\"']+)", RegexOption.IGNORE_CASE)
            .findAll(stemHtml ?: "")
            .mapNotNull { m ->
                val u = m.groupValues[1].trim()
                if (u.isBlank() || u.contains("popClose") || u.contains("/images/")) null
                else absolutize(u)
            }
            .distinct()
            .toList()

        // 选项：radio / checkbox 的 value + 后面那段文本
        val options = if (kind == QuestionKind.SINGLE || kind == QuestionKind.MULTI ||
            kind == QuestionKind.JUDGE
        ) parseOptions(block) else emptyList()

        // 已有作答：textarea / input 的 value，或 check_answer 标记
        val answerFieldId = "answer$qid"
        val existing = Regex(
            "(?is)<input[^>]*\\bid=\"$answerFieldId\"[^>]*\\bvalue=\"([^\"]*)\"",
        ).find(block)?.groupValues?.get(1)?.let { text(it) }
            ?: Regex("(?is)<textarea[^>]*\\bid=\"$answerFieldId\"[^>]*>(.*?)</textarea>")
                .find(block)?.groupValues?.get(1)?.let { text(it) }
            ?: options.filter { it.key.isNotBlank() }
                .joinToString("") { "" }  // 选项已勾选由 checked 决定，见下
        val checked = parseChecked(block)

        // ★ 已提交作业是只读页：答案不在 input/textarea 里，而在
        //   `stuAnswerContent` / `mark_answer` / `reading_answer` 这些展示块里。
        //   不解析它，已交的作业点进去就是「已答 0/N + 空白框」。
        // ★ 真实结构（2026-12 实测）：我的答案在 <dd class="textwrap stuAnswerContent ...">，
        //   不是 <div>；里面通常只有 <img>，文字为空。
        val myAnswerHtml = listOf(
            "(?is)<dd[^>]*class=\"[^\"]*stuAnswerContent[^\"]*\"[^>]*>(.*?)</dd>",
            "(?is)<div[^>]*class=\"[^\"]*stuAnswerContent[^\"]*\"[^>]*>(.*?)</div>",
            "(?is)<dd[^>]*class=\"[^\"]*mark_answer[^\"]*\"[^>]*>(.*?)</dd>",
        ).firstNotNullOfOrNull { p ->
            Regex(p).find(block)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
        }.orEmpty()

        val myAnswerText = htmlToText(myAnswerHtml)
            .replace("我的答案", "").replace("：", "").trim()

        // 本题得分：<div class="totalScore fr"><i>90</i>分</div>
        val parsedScore = Regex(
            "(?is)totalScore[^>]*>\\s*<i[^>]*>\\s*(\\d+(?:\\.\\d+)?)\\s*</i>",
        ).find(block)?.groupValues?.get(1)?.toDoubleOrNull()

        val myAnswerImages = Regex("<img[^>]+src=[\"']([^\"']+)", RegexOption.IGNORE_CASE)
            .findAll(myAnswerHtml.take(6000))
            .mapNotNull { m ->
                val u = m.groupValues[1].trim()
                if (u.isBlank() || u.contains("popClose") || u.contains("/images/")) null
                else absolutize(u)
            }
            .distinct()
            .toList()

        // 编辑器字段名：简答/填空在富文本模式下是 answerEditor{qid} 或 answerEditor{qid}1
        val editorFields = Regex(
            "(?is)<(?:textarea|input)[^>]*\\b(?:id|name)=\"(answerEditor$qid\\d*|answer$qid\\d*)\"",
        ).findAll(block).map { it.groupValues[1] }.distinct().toList()

        val blanks = when {
            editorFields.size > 1 -> editorFields.size
            kind == QuestionKind.FILL -> {
                val blankCount = Regex("\\[空\\]|（\\s*）|\\(\\s*\\)").findAll(stem).count()
                blankCount.coerceAtLeast(1)
            }
            else -> 0
        }

        return HomeworkQuestion(
            index = index,
            questionId = qid,
            kind = kind,
            typeValue = typeValue,
            stem = stem,
            stemImages = stemImages,
            options = options,
            // 只读页把答案放在展示块里 → 用解析出来的文本兜底
            existingAnswer = checked.ifBlank { existing }.ifBlank { myAnswerText },
            blanks = blanks,
            editorFields = editorFields,
            groupId = groupId,
            score = parsedScore,
            myAnswerImages = myAnswerImages,
            hasAnswerField = editorFields.isNotEmpty() ||
                Regex("answer$qid").containsMatchIn(block),
        )
    }

    /** 旧版列表式题干：`<div class="questionLi">`。 */
    private fun parseQuestionLi(html: String): List<HomeworkQuestion> {
        val re = Regex("(?is)<div[^>]*class=\"[^\"]*\\bquestionLi\\b[^\"]*\"[^>]*>")
        val marks = re.findAll(html).toList()
        if (marks.isEmpty()) return emptyList()
        return marks.mapIndexed { i, m ->
            val start = m.range.last + 1
            val end = if (i + 1 < marks.size) marks[i + 1].range.first else html.length
            val block = html.substring(start, end.coerceAtMost(html.length))
            val qid = Regex("\\bname=\"answer(\\d+)\"").find(block)?.groupValues?.get(1)
                ?: (i + 1).toString()
            parseOneBlock(qid, i + 1, block, html)
        }
    }

    /**
     * 选项解析。
     *
     * 超星两种写法都见过：
     *   `<input type="radio" value="A"> A. 选项文本`
     *   `<li><span class="num_option">A</span>选项文本</li>`
     */
    private fun parseOptions(block: String): List<QuestionOption> {
        val out = ArrayList<QuestionOption>(4)
        val inputRe = Regex(
            "(?is)<input\\b[^>]*\\btype=\"(?:radio|checkbox)\"[^>]*>",
        )
        inputRe.findAll(block).forEach { m ->
            val tag = m.value
            val value = Regex("\\bvalue=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty()
            val id = Regex("\\bid=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty()
            val after = block.substring(m.range.last + 1, (m.range.last + 400).coerceAtMost(block.length))
            val label = if (id.isNotBlank()) {
                Regex("(?is)<label[^>]*\\bfor=\"$id\"[^>]*>(.*?)</label>")
                    .find(block)?.groupValues?.get(1)
            } else null
            val optionText = htmlToText(label ?: after.take(200))
                .replace(Regex("^[A-Za-z][\\.、\\s]+"), "")
                .trim()
            if (value.isNotBlank()) {
                out += QuestionOption(key = value, label = value, text = optionText)
            }
        }
        if (out.isNotEmpty()) return out

        // li 写法
        Regex("(?is)<li\\b[^>]*>(.*?)</li>").findAll(block).forEach { m ->
            val t = htmlToText(m.groupValues[1]).trim()
            if (t.length in 1..200) {
                val key = t.take(1).uppercase()
                if (key.length == 1 && key[0] in 'A'..'Z') {
                    out += QuestionOption(
                        key = key,
                        label = key,
                        text = t.drop(1).trimStart('.', '、', ' ', '．'),
                    )
                }
            }
        }
        return out
    }

    /** 已勾选的选项字母。判断题会被转成 true/false，交给提交层处理。 */
    private fun parseChecked(block: String): String {
        val letters = ArrayList<String>()
        Regex("(?is)<input\\b[^>]*\\btype=\"(?:radio|checkbox)\"[^>]*>").findAll(block).forEach { m ->
            val tag = m.value
            val checked = tag.contains("checked", true) || tag.contains("check_answer", true)
            if (!checked) return@forEach
            val value = Regex("\\bvalue=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty()
            if (value.isNotBlank()) letters += value
        }
        return letters.sorted().joinToString("")
    }

    // ── 附件与上传凭证 ────────────────────────────────────────────

    /**
     * 作业附件。
     *
     * 两种写法都认：
     *   · `<p class="attach"><a href type>文件名</a></p>` —— 老编辑器
     *   · `<iframe class="attach-iframe" filename filetype filesize>` —— 新编辑器
     * iframe 那种没有可直接下载的 href，只能给出文件名。
     */
    fun parseAttachments(html: String): List<HomeworkAttachment> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<HomeworkAttachment>()

        Regex("(?is)<p[^>]*class=\"[^\"]*\\battach\\b[^\"]*\"[^>]*>(.*?)</p>")
            .findAll(html).forEach { m ->
                val a = Regex("(?is)<a\\b([^>]*)>(.*?)</a>").find(m.groupValues[1])
                    ?: return@forEach
                val attrs = a.groupValues[1]
                val href = text(
                    Regex("\\bhref=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty(),
                )
                val type = Regex("\\btype=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val name = htmlToText(a.groupValues[2]).trim()
                if (href.isNotBlank()) {
                    out += HomeworkAttachment(
                        name = name.ifBlank { "附件" },
                        href = absolutize(href),
                        type = type,
                    )
                }
            }

        Regex("(?is)<iframe\\b([^>]*)>").findAll(html).forEach { m ->
            val attrs = m.groupValues[1]
            if (!Regex("attach-iframe", RegexOption.IGNORE_CASE).containsMatchIn(attrs)) {
                return@forEach
            }
            val name = text(
                Regex("\\bfilename=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty(),
            ).trim()
            if (name.isBlank()) return@forEach
            val type = Regex("\\bfiletype=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty()
            val size = Regex("\\bfilesize=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty()
            if (out.none { it.name == name }) {
                out += HomeworkAttachment(name = name, type = type, size = size)
            }
        }
        return out
    }

    /**
     * 上传凭证。
     *
     * 页面里的 `UEDITOR_CONFIG.imageUrl` 带 `enc2` / `uid`，两个都在才能传；
     * 缺 enc2 一定失败，所以 [HomeworkUploadTicket.ready] 只看 enc2。
     */
    fun parseUploadTicket(html: String): HomeworkUploadTicket {
        if (html.isBlank()) return HomeworkUploadTicket()
        val imagePath = Regex("UEDITOR_CONFIG\\.imageUrl\\s*=\\s*[^\"']*\"([^\"]+)\"")
            .find(html)?.groupValues?.get(1).orEmpty()
        val filePath = Regex("UEDITOR_CONFIG\\.fileUrl\\s*=\\s*[^\"']*\"([^\"]+)\"")
            .find(html)?.groupValues?.get(1).orEmpty()

        val enc2 = param(imagePath, "enc2").ifBlank {
            Regex("[?&]enc2=([0-9a-fA-F]{8,})").find(html)?.groupValues?.get(1).orEmpty()
        }
        val uid = param(imagePath, "uid").ifBlank {
            Regex("[?&]uid=(\\d{4,})/").find(html)?.groupValues?.get(1).orEmpty()
        }

        val img = imagePath.ifBlank { "/ueditorupload/upload" }
        val file = filePath.ifBlank { "/ueditorupload/attachment?uploadtype=work" }
        return HomeworkUploadTicket(
            ready = enc2.isNotBlank(),
            imagePath = img,
            filePath = file,
            imageUrl = UPLOAD_BASE + img,
            fileUrl = UPLOAD_BASE + file,
            enc2 = enc2,
            uid = uid,
        )
    }

    /** 相对地址补全，附件链接用。 */
    fun absolutize(url: String): String {
        val u = url.trim()
        return when {
            u.startsWith("http", true) -> u
            u.startsWith("//") -> "https:$u"
            u.startsWith("/") -> "https://mooc1.chaoxing.com$u"
            else -> u
        }
    }

    private const val UPLOAD_BASE = "https://mooc1.chaoxing.com/upload-ans"
}
