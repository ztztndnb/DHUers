package com.dhuers.app.data

import android.util.Base64
import com.dhuers.app.data.local.Friend
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.data.model.StudentInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * 把课表压成一段可以发微信的文本。
 *
 * ★ 为什么需要这个
 *
 *   没有服务器，好友码只是一串数字，什么都不携带；用教务账号抓课表又得拿到对方密码。
 *   这条路径让「分享方」把课表导出成文本，接收方粘贴导入 —— 全程不碰任何账号密码，
 *   也不含 cookie / 登录态（那等于把账号交出去）。
 *
 * ★ 关于「加密」
 *
 *   这里做的是 **deflate 压缩 + Base64**，不是加密。课表本身不含密码、不含登录态，
 *   误发出去最多泄露一张课表。真要加密得双方先约定口令，那就又多一层沟通成本，
 *   对「发给室友看一眼」这个场景不划算。
 */
object FriendShare {

    private const val PREFIX = "SCHEDR1:"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 导出用的载荷：只保留「看课表」需要的东西 */
    @Serializable
    data class Payload(
        val code: String = "",
        val nickname: String = "",
        val account: String = "",
        val baseUrl: String = "",
        val xnm: Int = 0,
        val term: Int = 1,
        val student: StudentInfo = StudentInfo(),
        val courses: List<CourseBlock> = emptyList(),
        val periodTimes: List<PeriodTime> = emptyList(),
    )

    /** 课表 → 可粘贴的文本 */
    fun encode(payload: Payload): String {
        val raw = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            out.write(buf, 0, n)
        }
        deflater.end()
        return PREFIX + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** 文本 → 载荷；格式不对返回 null，不抛异常给 UI */
    fun decode(text: String): Payload? = runCatching {
        val t = text.trim().replace("\n", "").replace(" ", "")
        if (!t.startsWith(PREFIX)) return null
        val bytes = Base64.decode(t.removePrefix(PREFIX), Base64.NO_WRAP)
        val inflater = Inflater()
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && inflater.needsInput()) break
            out.write(buf, 0, n)
        }
        inflater.end()
        json.decodeFromString<Payload>(out.toString("UTF-8"))
    }.getOrNull()

    /** 导出的载荷 → 一个可以直接存起来的好友记录（没有密码，刷新按钮会提示） */
    fun toFriend(payload: Payload): Friend = Friend(
        id = UUID.randomUUID().toString(),
        code = payload.code,
        nickname = payload.nickname.ifBlank {
            payload.student.name.ifBlank { payload.account }
        },
        baseUrl = payload.baseUrl,
        account = payload.account,
        passwordEnc = "",
        cachedAt = System.currentTimeMillis(),
        xnm = payload.xnm,
        term = payload.term,
        student = payload.student,
        courses = payload.courses,
        periodTimes = payload.periodTimes,
    )
}
