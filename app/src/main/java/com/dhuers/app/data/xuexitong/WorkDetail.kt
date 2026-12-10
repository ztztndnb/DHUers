package com.dhuers.app.data.xuexitong

/**
 * 作业/考试的**原生**数据模型。
 *
 * 目的：不再把学习通网页版塞给用户看。
 *
 * 字段是照着网页版作答页的实际信息项逐一对齐的，力求"网页上有什么，原生页就有什么"：
 *   顶部：作业名、课程、题量、满分、作答窗口、发布者、批阅状态、我的得分
 *   每题：题号、题型、分值、我的得分、题干（文字+图片）、我的答案（文字+图片）、
 *        标准答案（文字+图片）、批阅评语、附件
 * 抽出来后用 Compose 按 App 既有视觉语言重画，用户完全看不到网页。
 *
 * 只描述"要展示什么"，不依赖 Android，便于离线单测。
 */
data class WorkDetail(
    /** 作业名，如「作业20261119」 */
    val title: String,
    /** 课程名，如「概率论与数理统计」 */
    val courseName: String = "",
    /** 题量，未知为 null */
    val questionCount: Int? = null,
    /** 满分，未知为 null */
    val fullScore: Double? = null,
    /** 我的得分（已批阅时才有） */
    val myScore: Double? = null,
    /** 作答开始时间文本，如「11-19 18:57」 */
    val startText: String = "",
    /** 作答截止时间文本，如「11-21 20:57」 */
    val endText: String = "",
    /** 任课教师 */
    val teacher: String = "",
    /** 发布者（网页版顶部「发布人」） */
    val publisher: String = "",
    /** 提交状态文本，网页版原样：「已提交」「未提交」「待批阅」「已批阅」 */
    val submitStateText: String = "",
    /** 剩余/耗时提示，网页版有「剩余时间」「用时」时抽出来 */
    val timeHint: String = "",
    /** 是否已提交 */
    val submitted: Boolean? = null,
    /** 批阅状态：待批阅 / 已批阅 / 未知 */
    val reviewState: ReviewState = ReviewState.UNKNOWN,
    /** 题目列表 */
    val questions: List<Question> = emptyList(),
    /** 说明/须知（网页版顶部的作业要求、注意事项） */
    val instructions: String = "",
    /**
     * 页面级提示（如「此附件仅支持打开 N 次」）。
     *
     * 学习通对已过截止、或附件受限的作业，不再下发题目，只给一条提示。
     * 这时把提示单独结构化展示，比塞进正文让用户看一堆空白要清楚得多。
     */
    val notice: String = "",
    /** 是否属于「作业已结束/受限，学习通不再提供题目」的情况 */
    val locked: Boolean = false,
    /** 无法解析出结构时，退化为正文纯文本（仍然不用网页，只是排版简单些） */
    val fallbackText: String = "",
    /**
     * 可以直接打开去作答的网页地址。
     *
     * 学习通的 dowork 页有签名校验，原生拿不到内容（实测直接 GET 返回 403）。
     * 所以「去作答」只能交给 WebView，但 URL 必须带齐签名参数：
     *   courseId / classId / cpi / workId / answerId / standardEnc / enc
     * 这些参数在详情页 HTML 里都有，解析时一并抽出来存好。
     */
    val answerUrl: String = "",
) {
    val hasStructure: Boolean get() = questions.isNotEmpty()

    /** 顶部摘要用的一行副标题 */
    fun subtitle(): String = listOfNotNull(
        courseName.takeIf { it.isNotBlank() },
        questionCount?.let { "$it 题" },
        fullScore?.let { "满分 ${fmt(it)}" },
        myScore?.let { "得分 ${fmt(it)}" },
    ).joinToString(" · ")

    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}

enum class ReviewState(val label: String) {
    PENDING("待批阅"),
    REVIEWED("已批阅"),
    UNKNOWN(""),
}

/** 一道题 */
data class Question(
    /** 题号，如 1 */
    val index: Int,
    /** 题型：简答题 / 单选题 / 填空题 … */
    val type: String = "",
    /** 分值 */
    val score: Double? = null,
    /** 题干纯文本 */
    val stem: String = "",
    /** 题干里的图片地址（学习通常把题目做成图片） */
    val stemImages: List<String> = emptyList(),
    /** 我的答案纯文本 */
    val myAnswer: String = "",
    /** 我的答案里的图片 */
    val myAnswerImages: List<String> = emptyList(),
    /** 标准答案纯文本 */
    val standardAnswer: String = "",
    /** 标准答案里的图片 */
    val standardAnswerImages: List<String> = emptyList(),
    /** 得分 */
    val gotScore: Double? = null,
    /** 老师批阅评语 */
    val comment: String = "",
    /** 老师批改的图片（批注截图、红笔标注等） */
    val commentImages: List<String> = emptyList(),
    /** 选项（选择题） */
    val options: List<String> = emptyList(),
    /** 附件名 */
    val attachments: List<String> = emptyList(),
    /** 是否已作答（未作答时作答区要给"去作答"的引导，而不是空白） */
    val answered: Boolean = false,
    /** 是否已批改 */
    val reviewed: Boolean = false,
)

/**
 * 把学习通作答页的 HTML 解析成 [WorkDetail]。
 *
 * 不用 Jsoup（项目没这个依赖），用手写的轻量标签扫描。
 * 设计原则：**任何一步解析失败都不能抛异常**，最坏情况返回带 fallbackText 的结果，
 * 让 UI 至少能显示纯文本，而不是白屏或崩溃。
 *
 * 解析策略（对页面改版有一定韧性）：
 *  1. 摘要类字段（题量/满分/得分/时间窗/教师/提交状态）用「标签词 + 冒号」正则扫全文，
 *     这些文案在学习通各版本里基本不变；
 *  2. 题目用「N.（题型）」锚点切段，再在段内找题干 / 我的答案 / 参考答案 / 评语；
 *  3. 图片统一绝对化，相对路径补 mooc1.chaoxing.com。
 */
object WorkHtmlParser {

    fun parse(html: String, fallbackUrl: String = ""): WorkDetail {
        if (html.isBlank()) return WorkDetail(title = "作业详情")

        val plain = stripTags(html)

        val title = firstGroup(html, Regex("""<h1[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL))
            .ifBlank {
                firstGroup(
                    html,
                    Regex("""class="[^"]*(?:workTitle|mark_title|title)[^"]*"[^>]*>(.*?)<""",
                        RegexOption.DOT_MATCHES_ALL),
                )
            }
            .ifBlank { "作业详情" }
            .trim()

        val courseName = pick(plain, """课程名称[：:]\s*([^\n]{1,60})""")
        val qCount = pick(plain, """题量[：:]\s*(\d+)""").toIntOrNull()
        val fullScore = pick(plain, """满分[：:]\s*([\d.]+)""").toDoubleOrNull()
        // 我的得分：网页版有多种写法（「我的得分：87」「得分：87 / 100」
        // 「成绩：87」「87 分」），逐个尝试；都拿不到时用每题得分汇总兜底
        val myScore = listOf(
            """我的得分[：:]?\s*([\d.]+)""",
            """(?:作业|总)?成绩[：:]?\s*([\d.]+)""",
            """得分[：:]?\s*([\d.]+)""",
            """([\d.]+)\s*分\s*(?:/|／|满分)""",
        ).firstNotNullOfOrNull { p -> pick(plain, p).toDoubleOrNull() }
        // 教师/发布人常常挤在同一行（「教师：李琴　　发布人：教务处」），
        // 必须在全角空格或下一个「xx：」标签处截断，否则会把后面的字段一起吞进来。
        val teacher = pick(plain, """(?:教师|任课教师)[：:]\s*([^\n\u3000:：\s]{1,30})""")
        val publisher = pick(plain, """(?:发布人|发布者)[：:]\s*([^\n\u3000:：\s]{1,30})""")

        // 作答时间窗口，兼容多种分隔符
        val window = Regex(
            """(\d{2}-\d{2}\s+\d{1,2}:\d{2}|\d{4}-\d{2}-\d{2}\s+\d{1,2}:\d{2})"""
                + """\s*(?:至|—|-|~|到)\s*"""
                + """(\d{2}-\d{2}\s+\d{1,2}:\d{2}|\d{4}-\d{2}-\d{2}\s+\d{1,2}:\d{2})"""
        ).find(plain)
        val startText = window?.groupValues?.get(1)?.trim().orEmpty()
        val endText = window?.groupValues?.get(2)?.trim().orEmpty()

        // 网页版顶部那句提交状态，原样保留给人看
        val submitStateText = listOf("待批阅", "已批阅", "已提交", "未提交", "已退回", "被打回")
            .firstOrNull { plain.contains(it) }.orEmpty()

        // 提交状态判定。
        //
        // 注意最后那条兜底：刚交完卷的作答页面上**没有**「已提交」这种文字，
        // 但它有「答案内容」—— 每题 textarea 里已经有 <img>/文字。
        // 这种情况必须判成已提交，否则详情页会一直显示「还没有作答 + 去作答」，
        // 用户以为没交上（实测就是这个现象）。
        val questionsForState = parseQuestions(html)
        val anyAnswer = questionsForState.any { it.answered }
        val submitted = when {
            plain.contains("未提交") || plain.contains("已退回") || plain.contains("被打回") -> false
            plain.contains("已提交") || plain.contains("待批阅") || plain.contains("已批阅") -> true
            anyAnswer -> true
            else -> null
        }

        val timeHint = listOf(
            pick(plain, """剩余[^\n]{0,20}"""),
            pick(plain, """用时[：:]?\s*([^\n]{1,20})"""),
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val instructions = pick(
            html,
            """(?:作业要求|注意事项|说明)[：:]?\s*</?[^>]*>?\s*([^\n]{2,200})""",
        )

        // 复用上面为判定提交状态就算好的结果，避免同一页重复解析两遍
        val questions = questionsForState

        // 总分缺失但每题都有得分时，汇总一个总分（网页版顶部也是这么算的）
        val summed = questions.mapNotNull { it.gotScore }.takeIf { it.isNotEmpty() }?.sum()
        val effectiveScore = myScore ?: summed

        // 批改状态：以「是否有分数 / 是否有评语 / 页面是否写了已批阅」综合判断。
        // 用户明确要求已批改的作业要能看到状态，所以宁可判成 REVIEWED 也不漏。
        val anyComment = questions.any { it.comment.isNotBlank() || it.gotScore != null }
        // 有题目就一定能判定批改状态：
        //   有分数/有评语 → 已批改
        //   否则（作业已出题但没有任何批阅痕迹）→ 待批阅
        // 只有连题目都没有（受限页）时才留 UNKNOWN，避免给出错误暗示。
        val review = when {
            effectiveScore != null || anyComment || plain.contains("已批阅") -> ReviewState.REVIEWED
            questions.isNotEmpty() || plain.contains("待批阅") -> ReviewState.PENDING
            else -> ReviewState.UNKNOWN
        }

        // 页面级提示：只认「作业已结束 / 无法查看」这类真正的状态说明。
        // 注意不要再匹配「附件仅支持打开 N 次」——那是隐藏弹窗模板的残缺文本，
        // 次数由 JS 运行时填入，静态抓取必然为空，展示出来只会让人困惑。
        val notice = Regex(
            """((?:作业|任务)[^\n]{0,10}(?:已结束|已截止|已关闭|不可再作答|已过期)[^\n]{0,20})""",
        ).find(plain)?.groupValues?.get(1)?.trim().orEmpty()

        // 没有题目 + 有明确结束提示 → 判定为受限
        val locked = questions.isEmpty() && notice.isNotBlank()

        // 去作答链接：签名参数只有页面里才有，必须从 HTML 里抽。
        // 优先级：
        //   ① 页面里现成的 dowork 带签名链接（最可靠，直接能用）
        //   ② 页面里的 dowork 相对/裸链接，补参数后拼绝对地址
        //   ③ 都抽不到 → 空串，UI 改走课程作业列表
        val answerUrl = extractAnswerUrl(html, fallbackUrl)

        // 诊断：解析结果落到 logcat，真机上一眼能看出卡在哪一步
        android.util.Log.d(
            "WorkParse",
            "title=$title questions=${questions.size} " +
                "answered=${questions.count { it.answered }} " +
                "reviewed=${questions.count { it.reviewed }} " +
                "imgs=${questions.sumOf { it.myAnswerImages.size }} " +
                "score=$effectiveScore review=$review notice=${notice.take(20)} " +
                "answerUrl=${answerUrl.take(90)}",
        )

        return WorkDetail(
            title = title,
            courseName = courseName,
            questionCount = qCount,
            fullScore = fullScore,
            myScore = effectiveScore,
            startText = startText,
            endText = endText,
            teacher = teacher,
            publisher = publisher,
            submitStateText = submitStateText,
            timeHint = timeHint,
            submitted = submitted,
            reviewState = review,
            questions = questions,
            instructions = instructions,
            notice = notice,
            locked = locked,
            // 没解析出题目时，把整页压成纯文本兜底
            fallbackText = if (questions.isEmpty()) plain.take(12000) else "",
            answerUrl = answerUrl,
        )
    }

    /**
     * 扫题目。
     *
     * 依据真机抓到的作答页结构（2026-11 实测，mooc1-api/examApi/intoexamorwork）：
     *
     *   <div class="mark_item">
     *     <h2 class="type_tit">一. 简答题（共1题，100分）</h2>
     *     <div class="... questionLi" id="question406427290" data="406427290">
     *       <div class="aiAreaContent">
     *         <h3 class="mark_name">1. <span class="colorShallow">(简答题)</span>
     *             <span class="qtContent">题干…</span></h3>
     *         <div class="mark_answer">
     *           <dl class="mark_fill" id="qb406427290">
     *             <dt><i>我的答案：</i><div class="mark_score">…</div></dt>
     *             <dd class="stuAnswerContent"><img src="…"/></dd>
     *           </dl>
     *         </div>
     *       </div>
     *     </div>
     *   </div>
     *
     * 旧实现靠「N.（题型）」这类文本锚点，真实页面里题号贴在 h3 内、
     * 题型在独立 span 里，锚点切段会错位。改为按 questionLi 块切分最稳。
     */
    private fun parseQuestions(html: String): List<Question> {
        val blocks = findQuestionBlocks(html)
        if (blocks.isEmpty()) return emptyList()

        return blocks.mapIndexed { i, block ->
            val qid = Regex("""id=["']question(\d+)["']""").find(block)
                ?.groupValues?.get(1).orEmpty()

            // 题号 + 题型：1. (简答题)
            val nameMatch = Regex(
                """class=["'][^"']*mark_name[^"']*["'][^>]*>(.*?)</h3>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            ).find(block)
            val nameRaw = nameMatch?.groupValues?.get(1).orEmpty()
            val idx = Regex("""^\s*(\d{1,3})""").find(stripTags(nameRaw))
                ?.groupValues?.get(1)?.toIntOrNull() ?: (i + 1)
            val type = Regex("""[（(]\s*([^）)]{1,14})\s*[）)]""")
                .find(stripTags(nameRaw))?.groupValues?.get(1)?.trim().orEmpty()

            // 题干：qtContent 里的内容（含图片）
            val stemRaw = Regex(
                """class=["'][^"']*qtContent[^"']*["'][^>]*>(.*?)</span>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            ).find(block)?.groupValues?.get(1)
                ?: cutAtFirst(nameRaw, listOf("我的答案", "正确答案"))

            // 我的答案：两种页面结构都要认。
            //
            // ① 已批阅页（旧结构，20261119 那种）：
            //      <dd class="stuAnswerContent"><img src="…"/></dd>
            //
            // ② 刚提交完的「作答页」（20261124 实测）：
            //      整个 claim 里根本没有 stuAnswerContent / mark_answer，
            //      答案放在 UE 编辑器的 textarea 里，且内容是 **HTML 转义**过的：
            //        <textarea id="answer406441453" ...>
            //          &lt;p&gt;&lt;img src="https://p.ananas.chaoxing.com/..."/&gt;&lt;/p&gt;
            //        </textarea>
            //      只按 ① 匹配的结果是「未作答」，而实际已经交上了 ——
            //      这正是用户看到「提交后还显示去作答」的原因。
            //
            // 顺序很重要：先试 ①，没有再试 ②，否则已批阅页会被覆盖成编辑器内容。
            val myAnswerRaw = Regex(
                """class=["'][^"']*stuAnswerContent[^"']*["'][^>]*>(.*?)</dd>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            ).find(block)?.groupValues?.get(1)
                ?: run {
                    // ★ 必须先把块内的 \u003C 还原，再匹配 textarea。
                    //
                    //   实测（2026-11 提交后的作答页）：
                    //   开标签是字面量 <textarea ...>，但**闭标签是 \u003C/textarea>**
                    //   （页面整体被包在 JS 字符串里，部分标签被转义了）。
                    //   直接匹配 </textarea> 永远失败，于是答案被判成空、
                    //   界面显示「还没有作答」—— 这就是用户反馈的现象。
                    val blockUnescaped = unescapeHtml(block)
                    Regex(
                        """<textarea[^>]*id=["']answer\d+["'][^>]*>(.*?)</textarea>""",
                        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
                    ).find(blockUnescaped)?.groupValues?.get(1)
                        // 内容本身还是 HTML 实体（&lt;p&gt;…），再解一次
                        ?.let { unescapeHtml(it) }
                        .orEmpty()
                }

            // 参考答案：必须先把 <script> 剔掉再匹配。
            //
            // 真机页面的 JS 里有一整段：
            //   var rightAnswer = source.find(".rightAnswerContent");
            //   ... html += "### 正确答案：\n"; ...
            // 旧实现在**原始 HTML** 上找 rightAnswer / "正确答案"，直接命中这段 JS
            // （实测 rightAnswer 出现 5 次、全部在脚本里），于是把「我的答案之后的内容」
            // 当成参考答案，造成参考答案图片 == 我的答案图片。必须先剥离脚本再判断。
            val blockNoScript = block
                .replace(
                    Regex("""<(script|style)[^>]*>.*?</\1>""",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
                    " ",
                )

            val hasRealStandard = blockNoScript.contains("rightAnswerContent") ||
                blockNoScript.contains("correctAnswer") ||
                // 「正确答案：」后面紧跟实际内容（不是 JS 拼接串）
                Regex("""正确答案[：:]\s*(?:<[^>]+>)*\s*\S""").containsMatchIn(blockNoScript)

            // 注意：真机页面里 <dd class="rightAnswerContent"></dd> 经常是**空内容**
            // （老师没写参考答案）。这种情况必须返回空，绝不能回落到我的答案，
            // 否则「参考答案图片」会复制一份「我的答案图片」。
            // 关键：这里的 </dd> 必须是**紧邻的**那个。
            // 真机结构是 <dd class="rightAnswerContent workTextWrap"></dd>（空），
            // 若用 (.*?)</dd> 跨行匹配，会越过这个空 dd 一直吃到后面别的 </dd>，
            // 把后续区块（含我的答案图片）一起吞进来。
            // 因此改用 [^<]* 限制内容不含标签，空 dd 就老老实实匹配到空串。
            val standardRaw = Regex(
                """class=["'][^"']*(?:rightAnswerContent|correctAnswer|answerCon)[^"']*["'][^>]*>([^<]*)""",
                RegexOption.IGNORE_CASE,
            ).find(blockNoScript)?.groupValues?.get(1).orEmpty()

            // 老师评语（批改）
            val commentRaw = Regex(
                """class=["'][^"']*(?:teacherComment|mark_comment|commentContent)[^"']*["'][^>]*>(.*?)</(?:dd|div|p)>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            ).find(block)?.groupValues?.get(1).orEmpty()

            // 分值：题头「（共1题，100分）」或本题「本题得分：40」
            val score = Regex("""[（(][^）)]{0,20}?(\d+(?:\.\d+)?)\s*分[）)]""")
                .findAll(stripTags(block))
                .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
                .lastOrNull()
            // 本题得分：真机页面的实际结构是
            //   <div class="mark_score"><div class="totalScore fr"><i>100</i>分</div></div>
            // 旧实现只找「本题得分：」，一辈子匹配不到 → 已批阅的作业被当成未批阅。
            // 这里按优先级依次尝试三种写法。
            val got = Regex(
                """class=["'][^"']*totalScore[^"']*["'][^>]*>\s*(?:<[^>]+>)*\s*(\d+(?:\.\d+)?)""",
                RegexOption.IGNORE_CASE,
            ).find(block)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""本题得分[：:]?\s*([\d.]+)""")
                    .find(stripTags(block))?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""(?:得分|分数)[：:]\s*([\d.]+)\s*分""")
                    .find(stripTags(block))?.groupValues?.get(1)?.toDoubleOrNull()

            val myAnswerText = stripTags(myAnswerRaw).trim()
                .removePrefix("：").removePrefix(":").trim().take(6000)
            val myAnsImgs = imagesIn(myAnswerRaw)

            // 未作答判定：答案区既无文字也无图片
            val answered = myAnswerText.isNotBlank() || myAnsImgs.isNotEmpty()

            Question(
                index = idx,
                type = type,
                score = score,
                stem = stripTags(stemRaw).trim().take(6000),
                stemImages = imagesIn(stemRaw),
                myAnswer = myAnswerText,
                myAnswerImages = myAnsImgs,
                standardAnswer = stripTags(standardRaw).trim().take(3000),
                standardAnswerImages = imagesIn(standardRaw),
                gotScore = got,
                comment = stripTags(commentRaw).trim().take(1000),
                // 批改图片：评语区 + 整块的批注图
                // 批改图片：只从评语区本身取，且必须有真实评语才取。
                // 旧写法还会从「批阅」之后的整段兜底，页面没有评语时会把后面
                // 其它区块的图片误当成批改图，同样需要在无 script 的文本上判断。
                commentImages = if (commentRaw.isNotBlank()) imagesIn(commentRaw) else emptyList(),
                options = optionsIn(block),
                attachments = attachmentNames(block),
                answered = answered,
                // 有分数或评语 → 已批改
                reviewed = got != null || commentRaw.isNotBlank(),
            )
        }
    }

    /**
     * 切出每道题的 HTML 块。
     *
     * 优先按 questionLi / id="questionN" 切；都没有时退回按 mark_name 切，
     * 保证页面微调后仍能出题。
     */
    private fun findQuestionBlocks(html: String): List<String> {
        // 主路径：questionN 容器
        val starts = Regex("""id=["']question(\d+)["']""").findAll(html).toList()
        if (starts.isNotEmpty()) {
            return starts.mapIndexed { i, m ->
                val from = m.range.first
                val to = starts.getOrNull(i + 1)?.range?.first ?: html.length
                html.substring(from, to)
            }
        }
        // 兜底：mark_name 出现处
        val alt = Regex("""class=["'][^"']*mark_name[^"']*["']""").findAll(html).toList()
        if (alt.isNotEmpty()) {
            return alt.mapIndexed { i, m ->
                val from = (m.range.first - 200).coerceAtLeast(0)
                val to = alt.getOrNull(i + 1)?.range?.first?.minus(200) ?: html.length
                html.substring(from, to.coerceAtLeast(from))
            }
        }
        return emptyList()
    }

    private fun cutAtFirst(text: String, marks: List<String>): String {
        var cut = text.length
        marks.forEach { m ->
            val i = text.indexOf(m)
            if (i >= 0 && i < cut) cut = i
        }
        return text.substring(0, cut)
    }

    /** 选择题选项：A. xxx / A、xxx */
    private fun optionsIn(seg: String): List<String> =
        Regex("""([A-H])\s*[.、．)]\s*([^<\n]{1,120})""")
            .findAll(stripTags(seg))
            .map { "${it.groupValues[1]}. ${it.groupValues[2].trim()}" }
            .distinct()
            .take(8)
            .toList()

    /**
     * 附件名：网页版附件区常见「附件：xxx.pdf」。
     *
     * 只用 \p{L}\p{N} 这类安全字符做文件名字符集，
     * 避免把前面的「附件：」中文标签一起吞进文件名。
     */
    private fun attachmentNames(seg: String): List<String> =
        Regex("""([\p{L}\p{N}_\-（）()\[\]【】 ]{1,60}\.(?:pdf|docx?|xlsx?|pptx?|zip|rar|jpg|png))""",
            setOf(RegexOption.IGNORE_CASE))
            .findAll(stripTags(seg))
            .map { it.groupValues[1].trim().trimStart('：', ':', '的') }
            .filter { it.isNotBlank() }
            .distinct()
            .take(6)
            .toList()

    /**
     * 抽「去作答」链接。
     *
     * 学习通的 dowork 页有服务端签名校验（原生直连返回 403），
     * 所以只能把带齐签名参数的 URL 交给 WebView 打开。参数清单：
     *   courseId / classId / cpi / workId / answerId / standardEnc / enc
     *
     * 抽取顺序（每一步都可能失败，失败就往下走，绝不抛异常）：
     *   ① 页面里的 <a href="...dowork?..."> 原样带签名 → 直接绝对化返回
     *   ② 页面 JS/变量里出现的 dowork 裸串 → 补协议与域名
     *   ③ 只有相对路径的 dowork → 按 referer 目录拼绝对地址
     *   ④ 一个 dowork 都没有 → 回落到当前详情 URL 本身。
     *      原生 OkHttp 直连它是 403，但 WebView 带完整 Cookie、JS 和正常 UA，
     *      能自己走完 302，所以交给它比自己拼一个必然被拒的链接靠谱。
     */
    private fun extractAnswerUrl(html: String, fallbackUrl: String): String {
        // ① 带 href 的锚点：优先找同时含 workId 与 enc 的
        val hrefCandidates = Regex(
            """href=["']([^"']*?dowork[^"']*)["']""",
            RegexOption.IGNORE_CASE,
        ).findAll(html).map { it.groupValues[1] }.toList()

        val withSign = hrefCandidates.firstOrNull { u ->
            u.contains("workId", true) && (u.contains("enc=", true) || u.contains("standardEnc", true))
        }
        if (withSign != null) {
            return absolutize(withSign, fallbackUrl)
        }

        // ② JS 字符串里的 dowork（没有 href 包裹，常见于 onclick / window.open）
        val rawCandidates = Regex(
            """(https?://[^"'\s<>]*?dowork[^"'\s<>]*)""",
            RegexOption.IGNORE_CASE,
        ).findAll(html).map { it.groupValues[1] }.toList()

        val rawWithSign = rawCandidates.firstOrNull { u ->
            u.contains("workId", true) && (u.contains("enc=", true) || u.contains("standardEnc", true))
        }
        if (rawWithSign != null) return rawWithSign

        // ③ 只有相对路径的 dowork，且页面能凑齐签名参数时才拼
        val relCandidate = hrefCandidates.firstOrNull { it.contains("workId", true) }
            ?: rawCandidates.firstOrNull()
        if (relCandidate != null && relCandidate.contains("workId", true)) {
            return absolutize(relCandidate, fallbackUrl)
        }

        // ④ 页面里根本没有 dowork：返回空串，交给 UI 用详情 URL 作为入口。
        //
        // ★ 这里不能直接返回 fallbackUrl。
        //   实测（2026-11）fallbackUrl 是
        //     https://mooc1-api.chaoxing.com/examApi/intoexamorwork?taskrefId=…&enc=…
        //   它是「详情页入口」，不是「作答页」。原生 OkHttp 请求它得到 403，
        //   WebView 打开它则显示作业详情网页版 —— 正是用户反馈的现象。
        //
        //   真正的 dowork 链接（带 cpi / answerId / standardEnc）只有学习通在
        //   详情页渲染时用 JS 拼出来，静态抓取拿不到。所以这里返回空串，
        //   由 UI 明确区分「拿到了作答链接」和「只能进详情页」两种情况。
        return ""
    }

    /** 把相对 / 协议无关 / 裸路径补成 https 绝对地址。 */
    private fun absolutize(url: String, referer: String): String {
        val u = url.trim().replace("&amp;", "&")
        return when {
            u.startsWith("http", ignoreCase = true) -> u
            u.startsWith("//") -> "https:$u"
            u.startsWith("/") -> "https://mooc1.chaoxing.com$u"
            else -> {
                // 相对路径：按 referer 的目录拼一次；失败就退回 mooc-ans 根
                val dir = referer.substringBefore("?").substringBeforeLast("/", "")
                if (dir.startsWith("http")) "$dir/$u" else "https://mooc1.chaoxing.com/mooc-ans/$u"
            }
        }
    }

    /** 抽出一段 HTML 里的图片地址（绝对化） */
    private fun imagesIn(html: String): List<String> =
        Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { m ->
                val src = m.groupValues[1].trim()
                when {
                    src.startsWith("http") -> src
                    src.startsWith("//") -> "https:$src"
                    src.startsWith("/") -> "https://mooc1.chaoxing.com$src"
                    src.isBlank() -> null
                    else -> "https://mooc1.chaoxing.com/$src"
                }
            }
            .filter { it.startsWith("http") }
            .distinct()
            .take(12)
            .toList()

    /**
     * 去标签 + 反转义 + 压空白。
     *
     * 关键：先把**隐藏的弹窗模板**整块删掉。
     *
     * 真机抓到的页面里有这样的节点：
     *   <div class="maskDiv" style="display:none;..." id="audioLimitTimesWinNew">
     *     <p class="audioLimitTimesTip">此附件仅支持打开 <span></span> 次，你已打开 <span></span> 次…</p>
     *   </div>
     * 其中的次数是 JS 运行时填进 span 的；我们只取静态 HTML、不执行 JS，
     * 于是抽出来就是「仅支持打开  次，你已打开  次」这种残缺句子。
     * 它压根不是作业内容，必须在文本化之前就整块移除。
     */
    fun stripTags(html: String): String {
        var s = html

        // ① 脚本 / 样式
        s = s.replace(
            Regex("""<(script|style)[^>]*>.*?</\1>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            " ",
        )
        // ② 只删「style 里明确 display:none」的容器。
        //
        // 曾经写成 (?:display\s*:\s*none|\bhidden\b)，有两个致命问题：
        //  a) \bhidden\b 会命中 aria-hidden / hidden-xs 这类**正常节点**，
        //     整块删掉后摘要区（题量/满分/作答时间）直接消失；
        //  b) .*?</div> 遇到嵌套 div 时只能跨到第一个 </div>，
        //     剩下的右括号留在文本里，反而把后续内容搅乱。
        // 现在仅匹配 display:none，且不跨多层结构，宁可留一点噪音也不误删正文。
        s = s.replace(
            Regex(
                """<div[^>]*style=["'][^"']*display\s*:\s*none[^"']*["'][^>]*>.*?</div>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ),
            " ",
        )
        // ③ 已知的弹窗模板类名，直接清掉（防止上面的正则漏网）
        s = s.replace(
            Regex(
                """<(?:div|p)[^>]*class=["'][^"']*(?:audioLimitTimes|maskDiv|popDiv|popHead)[^"']*["'][^>]*>.*?</(?:div|p)>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ),
            " ",
        )
        s = s.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        s = s.replace(Regex("""</(p|div|li|tr|h\d)>""", RegexOption.IGNORE_CASE), "\n")
        s = s.replace(Regex("""<[^>]+>"""), " ")
        s = s.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        s = s.replace(Regex("""[ \t\u00A0]+"""), " ")
        // 真实页面里会有成片的 \r\n + 空格占位，压成单个换行
        s = s.replace("\r", "\n")
        s = s.replace(Regex("""\n[ \t]*\n+"""), "\n")
        s = s.replace(Regex("""\n{2,}"""), "\n")
        // 去掉只有标点/空白的行
        s = s.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
        return s.trim()
    }

    /**
     * 反转义 HTML 实体与 JS Unicode 转义。
     *
     * 学习通把答案图片的 HTML 塞进 textarea 时做了两层转义，实测形态：
     *   &lt;p&gt;&lt;img src="…"/&gt;&lt;/p&gt;
     * 而页面整体又是被 JS 字符串包着的，所以还会出现：
     *   \u003Cimg src="…"\u003E
     * 两种都要还原，否则 imagesIn() 里的 <img 匹配不到，图片就显示不出来。
     */
    private fun unescapeHtml(s: String): String {
        var t = s
        // < / > 这类 JS 转义
        t = Regex("""\\u([0-9a-fA-F]{4})""").replace(t) { m ->
            runCatching {
                m.groupValues[1].toInt(16).toChar().toString()
            }.getOrDefault(m.value)
        }
        t = t.replace("&lt;", "<").replace("&gt;", ">")
        t = t.replace("&quot;", "\"").replace("&#34;", "\"")
        t = t.replace("&#39;", "'").replace("&apos;", "'")
        t = t.replace("&nbsp;", " ")
        t = t.replace("&amp;", "&")
        return t
    }

    private fun pick(text: String, pattern: String): String =
        Regex(pattern).find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    private fun firstGroup(text: String, regex: Regex): String =
        regex.find(text)?.groupValues?.getOrNull(1)?.let { stripTags(it) }.orEmpty()
}
