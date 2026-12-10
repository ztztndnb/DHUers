package com.dhuers.app.data.xuexitong

import android.content.Context

/**
 * 作答签名的本地暂存。
 *
 * 为什么需要存：
 *   签名（enc / standardEnc / answerId / cpi 等）只有 dowork 页里才有，
 *   而原生直连 dowork 会被 403 拒。
 *   所以流程是「先在 WebView 里打开一次作答页 → 抄下签名 → 之后原生就能重复使用」。
 *
 * 按 workId 分别存：不同作业的签名互不通用，混用会被服务端拒。
 * 有效期：签名会随作答状态变化（交卷后就失效），所以这里不设过期，
 * 由使用方在提交失败时主动清掉重抄。
 */
class WorkSignStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("work_sign", Context.MODE_PRIVATE)

    /** 存一份签名。写入后立刻可读，不依赖 commit 的返回值（apply 已足够）。 */
    fun save(sign: WorkSign) {
        if (sign.workId.isBlank()) return
        prefs.edit()
            .putString(key(sign.workId), encode(sign))
            .apply()
    }

    /** 读某个作业的签名；没有返回 null。 */
    fun load(workId: String): WorkSign? {
        val raw = prefs.getString(key(workId), null) ?: return null
        return decode(raw)
    }

    /** 提交失败时清掉，下次重新从 WebView 抄。 */
    fun clear(workId: String) {
        prefs.edit().remove(key(workId)).apply()
    }

    private fun key(workId: String) = "sign_$workId"

    /**
     * 用竖线分隔的简单编码。
     *
     * 不用 JSON 的理由：字段全是十六进制/数字，不含竖线，
     * 手写编解码比引一个序列化注解更省事，也不会因为字段增减而反序列化失败。
     */
    private fun encode(s: WorkSign): String = listOf(
        s.courseId, s.classId, s.cpi, s.workId,
        s.answerId, s.standardEnc, s.enc,
    ).joinToString("|")

    private fun decode(raw: String): WorkSign? {
        val parts = raw.split("|")
        if (parts.size < 7) return null
        return WorkSign(
            courseId = parts[0],
            classId = parts[1],
            cpi = parts[2],
            workId = parts[3],
            answerId = parts[4],
            standardEnc = parts[5],
            enc = parts[6],
        )
    }
}
