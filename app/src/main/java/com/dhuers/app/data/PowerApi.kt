package com.dhuers.app.data

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 天工「慧新E校」缴费平台的电费接口。
 *
 * 三个坑，都是实测撞出来的：
 *   1. 登录端点在 /berserker-auth/oauth/token，不是 charge-app 那套的 /blade-auth/xxx（那个是死路由）。
 *   2. 密码不能明文发。先 GET /berserker-secure/keyboard 拿「键位→字符」映射表和会话 uuid，
 *      再把密码每一位数字换成 numberKeyboard[d]，拼成 `<mapped>$1$<uuid>`。
 *      服务端只做反向查表，没有真加密——所以可以纯 Kotlin 复刻，不用 WebView。
 *   3. 业务接口的鉴权头叫 synjones-auth: bearer <token>，不是 Authorization。
 *
 * 电费是四层选择 + 一次读表（level 是「已经选了几层」，不是「要选的层」）：
 *   level=0                              → 校区    天津工业大学 = 1000
 *   level=1 & campus=1000                → 楼栋    东苑公寓10号楼 = 7710
 *   level=2 & building=7710              → 楼层    5层 = 7771
 *   level=3 & floor=7771                 → 房间    501房间 = 7772
 *   level=4 & type=IEC & room=7772       → 读数    137.78 度 / E-7772-006445
 *
 * 房间必须传列表里的 value（7772），手填 "501" 会命中另一个 MQTT 设备，读数恒为 0。
 */
object PowerApi {

    const val BASE = "http://wxykt.tiangong.edu.cn"

    /** 空调电费是另一套系统（hfopte 智能用电），跟照明完全无关，只是都落在同一页展示。 */
    private const val AIR_API = "http://39.98.190.195:8090/aircontroltest"
    private const val AIR_WEB = "http://air.hfopte.com/test/new/html"

    private const val CLIENT = "Basic bW9iaWxlX3NlcnZpY2VfcGxhdGZvcm06bW9iaWxlX3NlcnZpY2VfcGxhdGZvcm1fc2VjcmV0"
    private const val FEE_ITEM = "468"

    /** token 被别的设备顶掉时抛这个，调用方用存的密码重登一次再试。 */
    class AuthExpired(message: String) : Exception(message)

    data class Session(val token: String, val expiresIn: Long, val name: String)
    data class Node(val name: String, val value: String)
    data class Meter(
        val battery: String,
        val deviceName: String,
        val deviceCode: String,
        val roomId: String,
    )

    private fun open(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 18_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            setRequestProperty("Accept", "application/json")
        }

    private fun read(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            ?: return "HTTP ${conn.responseCode}"
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun encode(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }

    private fun keyboard(): Pair<String, String> {
        val conn = open("$BASE/berserker-secure/keyboard?type=Standard&order=0&synAccessSource=h5", "GET")
        val body = read(conn)
        val data = JSONObject(body).optJSONObject("data")
            ?: throw IllegalStateException("键盘接口没有 data：${body.take(120)}")
        val keys = data.optString("numberKeyboard")
        val uuid = data.optString("uuid")
        if (keys.length < 10 || uuid.isBlank()) {
            throw IllegalStateException("键盘数据不完整（keys=${keys.length}）")
        }
        return keys to uuid
    }

    /** 学号密码换 token，实测有效期 70 天。 */
    fun login(sno: String, password: String): Session {
        val (keys, uuid) = keyboard()
        val mapped = buildString {
            password.forEach { c ->
                val d = c - '0'
                if (d in 0..9) append(keys[d]) else append(c)
            }
        }
        val conn = open("$BASE/berserker-auth/oauth/token", "POST").apply {
            doOutput = true
            setRequestProperty("Authorization", CLIENT)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use {
            it.write(
                encode(
                    listOf(
                        "username" to sno,
                        "password" to "$mapped\$1\$$uuid",
                        "grant_type" to "password",
                        "scope" to "all",
                        "loginFrom" to "h5",
                        "logintype" to "snoNew",
                        "device_token" to "h5",
                        "synAccessSource" to "h5",
                    )
                ).toByteArray(Charsets.UTF_8)
            )
        }
        val body = read(conn)
        val json = runCatching { JSONObject(body) }.getOrElse {
            throw IllegalStateException("登录返回异常：${body.take(120)}")
        }
        val token = json.optString("access_token")
        if (token.isBlank()) {
            throw IllegalStateException(
                json.optString("message").ifBlank { json.optString("msg") }
                    .ifBlank { "登录失败：${body.take(120)}" }
            )
        }
        return Session(token, json.optLong("expires_in", 0), json.optString("name"))
    }

    private fun third(token: String, params: List<Pair<String, String>>): JSONObject {
        val conn = open("$BASE/charge/feeitem/getThirdData", "POST").apply {
            doOutput = true
            setRequestProperty("synjones-auth", "bearer $token")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use {
            it.write(encode(listOf("feeitemid" to FEE_ITEM) + params).toByteArray(Charsets.UTF_8))
        }
        return JSONObject(read(conn))
    }

    private fun nodes(token: String, params: List<Pair<String, String>>): List<Node> {
        val arr = third(token, params).optJSONObject("map")?.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { Node(it.optString("name"), it.optString("value")) }
        }
    }

    /** 校区。这所学校只有一个：天津工业大学。 */
    fun campuses(token: String): List<Node> =
        nodes(token, listOf("type" to "select", "level" to "0"))

    fun buildings(token: String, campus: String): List<Node> =
        nodes(token, listOf("type" to "select", "level" to "1", "campus" to campus))

    fun floors(token: String, campus: String, building: String): List<Node> =
        nodes(
            token,
            listOf(
                "type" to "select", "level" to "2",
                "campus" to campus, "building" to building,
            )
        )

    fun rooms(token: String, campus: String, building: String, floor: String): List<Node> =
        nodes(
            token,
            listOf(
                "type" to "select", "level" to "3",
                "campus" to campus, "building" to building, "floor" to floor,
            )
        )

    /** 读表。room 必须是房间列表里的 value，不是房间号文本。 */
    fun meter(
        token: String,
        campus: String,
        building: String,
        floor: String,
        room: String,
    ): Meter {
        val json = third(
            token,
            listOf(
                "type" to "IEC", "level" to "4",
                "campus" to campus, "building" to building,
                "floor" to floor, "room" to room,
            )
        )
        if (json.optInt("code", 0) != 200) {
            val code = json.optInt("code", 0)
            // charge 系接口用 message，blade-pay 用 msg，两个都要看
            val msg = json.optString("message").ifBlank { json.optString("msg") }
                .ifBlank { "查询失败（$code）" }
            if (code == 401) throw AuthExpired(msg)
            throw IllegalStateException(msg)
        }
        val map = json.optJSONObject("map") ?: throw IllegalStateException("返回缺少 map")
        val show = map.optJSONObject("showData") ?: JSONObject()
        val data = map.optJSONObject("data") ?: JSONObject()
        return Meter(
            battery = show.optString("剩余电量", "—"),
            deviceName = show.optString("设备名称", ""),
            deviceCode = show.optString("设备编号", data.optString("deviceCode")),
            roomId = data.optString("roomId", room),
        )
    }

    fun payUrl(): String = "$BASE/charge-app/#/pays?id=$FEE_ITEM"

    // ── 空调电费（hfopte 智能用电）────────────────────────────────
    //
    // 这套系统没有登录，靠 URL 里的宿舍标识定位：
    //   user_info      = 校区_楼栋_房间，例如「东苑_东苑10号楼_501」
    //   dormitory_id   = DY-1000-0501（DY=天津工业，TD=石家庄铁道，TY=天津外国语）
    // 余额接口是明文 POST，参数就是上面这几个字段拆开。

    /**
     * 查空调余额。
     *
     * @param userInfo 形如「东苑_东苑10号楼_501」
     * @param dormitoryId 形如「DY-1000-0501」
     */
    fun airBalance(userInfo: String, dormitoryId: String): String {
        val parts = userInfo.split("_")
        val campus = parts.getOrElse(0) { "" }
        val building = parts.getOrElse(1) { "" }
        val number = parts.getOrElse(2) { "" }
        if (dormitoryId.isBlank() || number.isBlank()) {
            throw IllegalStateException("空调宿舍没填完整")
        }
        val conn = open("$AIR_API/findmoney.php/", "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use {
            it.write(
                encode(
                    listOf(
                        "campus" to campus,
                        "dormitory_building" to building,
                        "dormitory_number" to number,
                        "dormitory_id" to dormitoryId,
                    )
                ).toByteArray(Charsets.UTF_8)
            )
        }
        val body = read(conn)
        val json = runCatching { JSONObject(body) }.getOrElse {
            throw IllegalStateException("空调接口返回异常：${body.take(120)}")
        }
        if (json.optInt("code", 0) != 200) {
            throw IllegalStateException(json.optString("msg").ifBlank { "空调余额查询失败" })
        }
        return json.optString("money", "—")
    }

    /** 空调可选校区（缴费页写死的三个）。 */
    val AIR_CAMPUSES = listOf("东苑", "西苑", "北苑")

    private fun airPost(path: String, form: List<Pair<String, String>>): JSONObject {
        val conn = open("$AIR_API/$path", "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(encode(form).toByteArray(Charsets.UTF_8)) }
        val body = read(conn)
        return runCatching { JSONObject(body) }.getOrElse {
            throw IllegalStateException("空调接口返回异常：${body.take(120)}")
        }
    }

    /** 某校区下的宿舍楼。 */
    fun airBuildings(campus: String): List<String> {
        val json = airPost(
            "getuserbuilding.php/",
            listOf("campus" to campus, "university" to "天津工业大学"),
        )
        val arr = json.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            arr.optJSONObject(it)?.optString("dormitory_building")?.takeIf { s -> s.isNotBlank() }
        }
    }

    /** 某宿舍楼下的房间号。 */
    fun airRooms(campus: String, building: String): List<String> {
        val json = airPost(
            "getuserroom.php/",
            listOf(
                "campus" to campus,
                "dormitory_building" to building,
                "university" to "天津工业大学",
            ),
        )
        val arr = json.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            arr.optJSONObject(it)?.optString("dormitory_number")?.takeIf { s -> s.isNotBlank() }
        }
    }

    /**
     * 三级选完之后拿 dormitory_id。
     *
     * 这一步就是官方缴费页「选完房间自动带出宿舍信息」的那次请求，
     * 返回里带 dormitory_id（形如 DY-1000-0501），后面查余额和充值都用它。
     */
    fun airBind(campus: String, building: String, number: String): Pair<String, String> {
        val json = airPost(
            "getuserinfo.php/",
            listOf(
                "campus" to campus,
                "dormitory_building" to building,
                "dormitory_number" to number,
                "university" to "天津工业大学",
            ),
        )
        val id = json.optString("dormitory_id")
        if (id.isBlank()) {
            throw IllegalStateException(json.optString("msg").ifBlank { "这个房间没有空调账户" })
        }
        return listOf(campus, building, number).joinToString("_") to id
    }

    /** 空调充值页（在线充值，微信支付）。 */
    fun airRechargeUrl(userInfo: String, dormitoryId: String): String =
        "$AIR_WEB/recharge_tjgy.html?user_info=${URLEncoder.encode(userInfo, "UTF-8")}" +
            "&dormitory_id=${URLEncoder.encode(dormitoryId, "UTF-8")}"

    /** 空调充值记录。 */
    fun airRechargeRecordUrl(userInfo: String, dormitoryId: String): String =
        "$AIR_WEB/recharge-record-tjgy.html?user_info=${URLEncoder.encode(userInfo, "UTF-8")}" +
            "&dormitory_id=${URLEncoder.encode(dormitoryId, "UTF-8")}"
}
