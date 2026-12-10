package com.dhuers.app.data.xuexitong.homework

/**
 * 学习通作业的领域模型。
 *
 * 这一套是重写版：与旧 `WorkDetail` 并存，但互不依赖。
 * 设计原则有两条：
 *   1. 解析结果全部是不可变数据类 —— 解析器是纯函数，能拿真实 HTML 离线回归；
 *   2. 任何字段缺省都保留「空字符串而不是 null」 —— 提交时少一个空指针分支。
 */

/** 作业类型。列表页里同一条 li 既可能是作业也可能是考试，处理方式不同。 */
enum class HomeworkKind { HOMEWORK, EXAM, OTHER }

/**
 * 作业列表条目，对应 `mooc2/work/list` 里的一个 `<li ... goTask ...>`。
 *
 * [key] 是列表内唯一键：优先 taskrefId（workId），没有就退化成 act_<activeId>。
 * [encTask] 是打开作答页必需的签名，缺了它超星只会给「作业详情」只读页。
 */
data class HomeworkItem(
    val key: String = "",
    val name: String = "",
    val courseName: String = "",
    val courseId: String = "",
    val classId: String = "",
    val workId: String = "",
    val encTask: String = "",
    val cpi: String = "",
    val answerId: String = "",
    val statusText: String = "",
    val leftText: String = "",
    val isDone: Boolean = false,
    val isClosed: Boolean = false,
    val leftMinutes: Int = Int.MAX_VALUE,
    val kind: HomeworkKind = HomeworkKind.HOMEWORK,
    val href: String = "",
) {
    /** 是否还来得及交：未完成、未截止、且有剩余时间或未知剩余。 */
    val actionable: Boolean
        get() = !isDone && !isClosed

    /** 进入作答页需要的签名是否齐了。 */
    val canOpen: Boolean
        get() = encTask.isNotBlank() && courseId.isNotBlank() && classId.isNotBlank()
}

/** 课程凭证。`interaction` 页解析出来，缓存 10 分钟。 */
data class HomeworkCredential(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val stuenc: String = "",
    val t: String = "",
    val workEnc: String = "",
) {
    val usable: Boolean
        get() = courseId.isNotBlank() && classId.isNotBlank() && cpi.isNotBlank() &&
            workEnc.isNotBlank()
}

/** 题型。取值来自作答页的 `answertype{N}`，映射规则见 [HomeworkParser.kindOf]。 */
enum class QuestionKind { SINGLE, MULTI, JUDGE, FILL, ESSAY, GROUP, UNKNOWN }

/** 一个选项。key 是作答时要发的字母（A/B/C…），label 是显示用的。 */
data class QuestionOption(
    val key: String = "",
    val label: String = "",
    val text: String = "",
)

/**
 * 一道题。
 *
 * [answers] 是服务端已有的作答内容（未交作业通常为空，已暂存则非空）；
 * [editorFields] 是填空/简答编辑器在表单里的真实字段名，多空时必须逐名提交，
 * 这是旧实现漏掉的那一块。
 */
data class HomeworkQuestion(
    val index: Int = 0,
    val questionId: String = "",
    val kind: QuestionKind = QuestionKind.UNKNOWN,
    val typeValue: String = "",
    val stem: String = "",
    /** 题干里配的图（老师出的题面图，不是我的答案）。 */
    val stemImages: List<String> = emptyList(),
    val options: List<QuestionOption> = emptyList(),
    val existingAnswer: String = "",
    val score: Double? = null,
    val blanks: Int = 0,
    val editorFields: List<String> = emptyList(),
    val groupId: String = "",
    val groupStem: String = "",
    val hasAnswerField: Boolean = true,
    /** 已提交作业里「我的答案」配的图（只读页才有）。 */
    val myAnswerImages: List<String> = emptyList(),
)

/** 作答页解析结果，提交时需要的全部信息都在这里。 */
data class HomeworkDetail(
    val pageUrl: String = "",
    val title: String = "",
    val courseName: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val workId: String = "",
    val answerId: String = "",
    val encWork: String = "",
    val totalQuestionNum: String = "",
    val formAction: String = "",
    val hiddenPairs: List<Pair<String, String>> = emptyList(),
    val randomOptions: Boolean = false,
    val questions: List<HomeworkQuestion> = emptyList(),
    val deadlineText: String = "",
    /** 作业满分（页面里「满分: 100」）。 */
    val fullScore: Double? = null,
    val submitted: Boolean = false,
    val readOnly: Boolean = false,
    /** 老师挂的附件，能下载但不在 App 内打开。 */
    val attachments: List<HomeworkAttachment> = emptyList(),
    /** 上传凭证；ready = false 时 UI 应把上传按钮置灰。 */
    val upload: HomeworkUploadTicket = HomeworkUploadTicket(),
    /** 这门课要求先过人脸（页面里出现 startface / 人脸信息采集）。 */
    val faceRequired: Boolean = false,
    /** 页面结构无法识别时的兜底正文，UI 直接显示，不当成「没题目」。 */
    val fallbackText: String = "",
) {
    val hasStructure: Boolean get() = questions.isNotEmpty()

    /** 这道作业是否可以在这里写入：能拿到 enc_work 才有提交表单。 */
    val canSubmit: Boolean get() = !readOnly && encWork.isNotBlank()
}

/** 提交结果。判据看 JSON 里的 status，不看 HTTP 状态码。 */
data class HomeworkSubmitResult(
    val ok: Boolean = false,
    val rejected: Boolean = false,
    val statusCode: Int = 0,
    val message: String = "",
    val savedQuestionCount: Int = 0,
    /** 提交后回读校验：null 表示没做（暂存或回读失败）。 */
    val readback: HomeworkReadback? = null,
)

/** 上传凭证，作答页里解析出来。缺 enc2 就无法上传图片/附件。 */
data class HomeworkUploadTicket(
    val ready: Boolean = false,
    val imagePath: String = "",
    val filePath: String = "",
    val imageUrl: String = "",
    val fileUrl: String = "",
    val enc2: String = "",
    val uid: String = "",
)

/** 作业附件（老师挂在题干/题目上的文件）。 */
data class HomeworkAttachment(
    val name: String = "",
    val href: String = "",
    val type: String = "",
    val size: String = "",
)

/** 上传结果。[ok] 为真时 [url] 可直接嵌进答案 HTML。 */
data class HomeworkUploadResult(
    val ok: Boolean = false,
    val url: String = "",
    val objectId: String = "",
    val name: String = "",
    val message: String = "",
)

/**
 * 9010 图片验证码挑战。
 *
 * 口袋的做法是：把超星挡住时返回的那张页面里的「图片地址 + form action + 字段」
 * 解析出来，在自己界面里显示图片让用户输入，再 POST 回去。
 * 这样不用跳出 App 去浏览器过验证。
 */
data class CaptchaChallenge(
    val imgUrl: String = "",
    val formAction: String = "",
    val fields: List<Pair<String, String>> = emptyList(),
    val codeName: String = "",
    val method: String = "POST",
    val pageUrl: String = "",
)

/** 回读校验结果：提交后重新拉作答页，把答案逐题比一遍。 */
data class HomeworkReadback(
    val checked: Int = 0,
    val matched: Int = 0,
    val missing: List<String> = emptyList(),
    val samples: List<String> = emptyList(),
) {
    val allMatched: Boolean get() = checked > 0 && missing.isEmpty()
}

/** 聚合视图：作业页顶部那一条汇总。 */
data class HomeworkSummary(
    val courseCount: Int = 0,
    val todoCount: Int = 0,
    val todayCount: Int = 0,
    val doneCount: Int = 0,
    val expiredCount: Int = 0,
    val nearestMinutes: Int = Int.MAX_VALUE,
) {
    /** 「最近 344 小时」之类的人话文案。 */
    fun nearestText(): String = when {
        nearestMinutes == Int.MAX_VALUE -> ""
        nearestMinutes <= 0 -> "已截止"
        nearestMinutes < 60 -> "最近剩 $nearestMinutes 分钟"
        nearestMinutes < 24 * 60 -> "最近剩 ${nearestMinutes / 60} 小时"
        else -> "最近剩 ${nearestMinutes / (24 * 60)} 天"
    }
}

/** 刷新失败的原因分类，UI 按类型给不同文案与操作。 */
enum class HomeworkError {
    NONE,
    NEED_LOGIN,
    FORBIDDEN,      // 403
    CAPTCHA,        // 9010
    FREQ,           // 频率限制
    OFFLINE,
    STRUCTURE,      // 页面结构变了
    COOLING,        // 本地冷却中，没发请求
    FACE,           // 这门课要求先过人脸
    READ_ONLY,      // 拿到的是只读详情页
}
