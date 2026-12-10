package com.dhuers.app.data

import android.content.Context
import com.chaquo.python.Python
import com.dhuers.app.data.local.Crypto
import com.dhuers.app.data.local.Friend
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.data.model.StudentInfo
import com.dhuers.app.data.model.mergeContiguousCourses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 用「对方的教务账号」抓一份课表回来。
 *
 * ★ 这是没有服务器时唯一可行的「看好友课表」方式
 *
 *   两台手机之间没有数据通道，所以只能由本机拿对方的账号密码登录一次教务，
 *   把课表抓下来存在本地（见 [Friend]）。
 *
 * ★ 目前只支持不需要验证码的后端
 *
 *   金智（梧州）一次登录即可；URP（天津）登录要图形验证码，脚本会抛 NEED_CAPTCHA，
 *   这里转成明确提示，而不是让用户对着「登录失败」猜。
 */
object FriendFetcher {

    suspend fun fetch(
        context: Context,
        baseUrl: String,
        account: String,
        password: String,
        code: String = "",
        nickname: String = "",
    ): Result<Friend> = withContext(Dispatchers.IO) {
        runCatching {
            // ★ 先注入会话目录与后端地址。
            //   wzzy_bridge 是模块级状态（BASE / ROOT / _COOKIE_DIR），
            //   不 configure 就会沿用上一次调用留下的值 —— 用户在多所学校之间切过之后，
            //   这里可能拿着上一所的地址去请求，表现就是「登录页里找不到 _sessionid」。
            runCatching {
                Python.getInstance().getModule("wzzy_bridge").callAttr(
                    "configure",
                    java.io.File(context.applicationContext.filesDir, "wzzy").absolutePath,
                    baseUrl,
                )
            }

            val bridge = Python.getInstance().getModule("schedule_bridge")
            val raw = bridge.callAttr(
                "fetch_schedule",
                account,
                password,
                0,      // year：教务自己决定当前学期
                0,      // term
                false,  // want_term_start
                baseUrl,
                "",     // captcha
            ).toString()

            val root = JSONObject(raw)
            val items = root.optJSONArray("courses") ?: JSONArray()
            val courses = buildList {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val name = item.optString("course").ifBlank { continue }
                    val day = item.optString("week_day").toIntOrNull()
                        ?: item.optInt("week_day", -1)
                    if (day !in 1..7) continue
                    val weeksArr = item.optJSONArray("weeks_arr") ?: JSONArray()
                    val weeks = buildList {
                        for (w in 0 until weeksArr.length()) add(weeksArr.optInt(w))
                    }.filter { it > 0 }
                    if (weeks.isEmpty()) continue
                    val (start, end) = parseSection(item.optString("section").ifBlank { "1" })
                    add(
                        CourseBlock(
                            name = name,
                            place = item.optString("place"),
                            teacher = item.optString("teacher"),
                            campus = item.optString("campus"),
                            dayOfWeek = day,
                            startPeriod = start,
                            endPeriod = end,
                            weeks = weeks,
                            weeksText = item.optString("weeks_text"),
                            isOneOff = item.optBoolean("is_one_off", false),
                        ),
                    )
                }
            }.mergeContiguousCourses()

            if (courses.isEmpty()) {
                throw IllegalStateException("登录成功，但这学期没有抓到课程")
            }

            // 她的作息：教务侧返回的 section 起止时间，渲染课表时用自己的那套
            val periods = runCatching {
                val arr = root.optJSONArray("sections") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val st = o.optString("start").split(":")
                        val et = o.optString("end").split(":")
                        if (st.size != 2 || et.size != 2) continue
                        add(
                            PeriodTime(
                                period = o.optInt("period"),
                                startHour = st[0].toIntOrNull() ?: continue,
                                startMinute = st[1].toIntOrNull() ?: continue,
                                endHour = et[0].toIntOrNull() ?: continue,
                                endMinute = et[1].toIntOrNull() ?: continue,
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())

            Friend(
                id = UUID.randomUUID().toString(),
                code = code.trim().uppercase(),
                nickname = nickname.trim().ifBlank { account },
                baseUrl = baseUrl,
                account = account,
                passwordEnc = runCatching { Crypto.encrypt(password) }.getOrDefault(""),
                cachedAt = System.currentTimeMillis(),
                xnm = root.optInt("year", 0),
                term = root.optInt("term", 1),
                student = StudentInfo(
                    name = root.optString("username"),
                    studentId = account,
                    className = root.optString("class_name"),
                ),
                courses = courses,
                periodTimes = periods,
            )
        }.recoverCatching { e ->
            val msg = e.message.orEmpty()
            throw IllegalStateException(
                when {
                    msg.contains("NEED_CAPTCHA") ->
                        "这所学校登录需要图形验证码，好友课表暂时抓不了"
                    msg.contains("账号") || msg.contains("密码") -> "账号或密码不对"
                    msg.isBlank() -> "抓取失败，检查网络或教务是否可访问"
                    else -> msg
                },
                e,
            )
        }
    }

    /** "1-2" / "3" / "10-13" → (start, end) */
    private fun parseSection(raw: String): Pair<Int, Int> {
        val parts = raw.trim().split("-", "—", "~").mapNotNull { it.trim().toIntOrNull() }
        return when {
            parts.isEmpty() -> 1 to 1
            parts.size == 1 -> parts[0] to parts[0]
            else -> parts[0] to parts[1]
        }
    }
}
