package com.dhuers.app.data.xuexitong.homework

/**
 * 超星风控的识别与冷却。
 *
 * 阈值全部照抄口袋微工具箱（它是拿真号试出来的）：
 *   · 403 Forbidden       → 冷却 2 分钟；连续两次失败 → 冷却 10 分钟
 *   · 9010 图片验证码      → 冷却 1 小时（要人去网页过验证，程序无法自动过）
 *   · 访问过于频繁         → 冷却 2 分钟
 *
 * 冷却期内**不发任何请求**，直接返回带原因的错误。这不是保守，
 * 是为了避免「越急越封」—— 风控计数只会因为你继续打而上涨。
 */
object HomeworkGuard {

    const val COOL_FORBIDDEN_MS = 2L * 60 * 1000
    const val COOL_HARD_MS = 10L * 60 * 1000
    const val COOL_CAPTCHA_MS = 60L * 60 * 1000
    const val COOL_FREQ_MS = 2L * 60 * 1000

    /** 连续失败达到这个次数就升级成长时间冷却。 */
    private const val MAX_STREAK = 2

    private var blockUntil = 0L          // 频率/403 冷却
    private var captchaUntil = 0L        // 9010 冷却
    private var streak = 0               // 连续失败次数
    private var lastFailAt = 0L

    /**
     * 冷却已停用。
     *
     * 这套 403/9010 冷却是从口袋微工具箱抄来的，它默认「超星随时在风控」，
     * 于是每次被挡就把自己关一小时 —— 实际用起来是「明明能刷，App 自己不动了」。
     * 现在一律返回 0：不拦自己的请求，超星给什么就显示什么。
     */
    @Synchronized
    fun remainingMs(now: Long = System.currentTimeMillis()): Long = 0L

    @Synchronized
    fun isCaptchaCooling(now: Long = System.currentTimeMillis()): Boolean =
        captchaUntil > now

    /** 请求前不再做任何拦截。 */
    fun ensure(now: Long = System.currentTimeMillis()) {
        // 故意留空：不因为「可能被风控」而拒绝发请求。
    }

    /**
     * 识别一次响应属于哪类问题。
     *
     * @param code HTTP 状态码
     * @param body 响应正文
     * @param looksLikeList 正文里是否含作业列表骨架（goTask / enc_task）。
     *        含骨架时不做「短页面」判定，避免把正常页误判成风控页。
     */
    fun classify(code: Int, body: String, looksLikeList: Boolean = false): HomeworkError {
        val text = body
        if (code == 403 || text.contains("403 Forbidden") || text.contains("<title>403")) {
            return HomeworkError.FORBIDDEN
        }
        // 验证码识别已停用：不再解析 9010 / captchaCaptchaId，
        // 页面被挡就按「拒绝访问」处理，交给用户自己决定刷新还是等。
        if (!looksLikeList) {
            if (text.contains("访问过于频繁") || text.contains("请求过于频繁") ||
                text.contains("操作太频繁") || text.contains("系统繁忙") ||
                text.contains("安全验证") || text.contains("访问异常")
            ) {
                return HomeworkError.FREQ
            }
            if (text.contains("passport2.chaoxing.com/login") ||
                text.contains("请先登录") || text.contains("fanyalogin")
            ) {
                return HomeworkError.NEED_LOGIN
            }
        }
        return HomeworkError.NONE
    }

    /** 一次请求成功后调用：清掉连续失败计数。 */
    @Synchronized
    fun onSuccess() {
        streak = 0
    }

    /** 失败不再累计任何计数，也不写冷却。 */
    @Synchronized
    fun onFailure(kind: HomeworkError, now: Long = System.currentTimeMillis()) {
        // 故意留空
    }

    /** 手动清空（重新登录后调用，会话换了一个人，旧计数没有意义）。 */
    @Synchronized
    fun reset() {
        blockUntil = 0L
        captchaUntil = 0L
        streak = 0
        lastFailAt = 0L
    }
}
