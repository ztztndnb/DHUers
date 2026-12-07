package com.schedule.rachelding.data.xuexitong

import android.content.Context
import com.schedule.rachelding.TimetableApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 一间可预约的房间（楼层 / 阅览区） */
data class SeatRoom(
    val id: String,
    val name: String,
    val openText: String,
    val capacity: Int,
    val available: Int,
)

/** 一个可预约时段 */
data class SeatInterval(val start: String, val end: String) {
    val label: String get() = "$start-$end"
}

/** 一个 30 分钟格子的情况；freeSeats<=0 表示这一格已经约满 */
data class SeatSlot(
    val start: String,
    val end: String,
    val freeSeats: Int,
    /** 落在场馆的暂停预约区间（*PauseTimes）里 */
    val paused: Boolean = false,
) {
    val label: String get() = "$start-$end"
    val full: Boolean get() = freeSeats <= 0

    /** 约满或被暂停：置灰、不可点 */
    val unavailable: Boolean get() = full || paused
}

/** 选座页需要的全部数据：时段切片 + 每个座位已被占用的区间 */
data class DayPlan(
    val slots: List<SeatSlot>,
    val capacity: Int,
    val startSeatNum: Int,
    val reserves: Map<Int, List<Pair<Long, Long>>>,
    /** 服务端标记不可预约的座位（seatAttributes 里 isReserve==0） */
    val disabledSeats: Set<Int> = emptySet(),
) {
    /** 该座位在 [startMs, endMs) 内是否已被占 */
    fun seatBusy(seatNum: Int, startMs: Long, endMs: Long): Boolean =
        reserves[seatNum]?.any { (s, e) -> s < endMs && e > startMs } == true

    companion object {
        val EMPTY = DayPlan(emptyList(), 0, 1, emptyMap())
    }
}

/**
 * 学习通「座位预约」。
 *
 * ── 接口是怎么来的 ────────────────────────────────────────────────
 * 页面前端在 `staticreserve/js/src/front/apps/seatengine/`，
 * 提交签名在 `submitVerify.min.js`（jsjiami 混淆），还原出来是：
 *
 *     keys = Object.keys(paramObj).sort()
 *     s = '[' + document.querySelector('#submit_enc').value + ']'
 *     for (k of keys) s += '[' + k + '=' + paramObj[k] + ']'
 *     enc = md5(s)
 *
 * 盐值 `#submit_enc` 在 select 页面 HTML 里，每次打开页面都会变，
 * 所以提交前要先请求一次页面把盐抠出来。
 *
 * ── 学校相关的几个常量 ────────────────────────────────────────────
 * deptIdEnc / seatId / seatIdEnc 是这所学校（梧州职业学院）预约点的标识，
 * 从页面 JS 里读出来的；换学校时要跟着换。
 */
class SeatRepository(context: Context) {

    private val app = context.applicationContext as TimetableApp
    private val cookieJson: String get() = app.container.xuexitong.cookieJson()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 最近一次 risk/check/config 的原文，用来判断这次提交需不需要易盾 token */
    private var lastRisk: String = ""

    /** 取到盐的那个页面 URL，提交时当 Referer 用（必须同源同路径） */
    private var lastSaltPage: String = ""

    companion object {
        const val DEPT_ID_ENC = "28268795befd8205"
        const val SEAT_ID = "1416"
        const val SEAT_ID_ENC = "6cf15a1ad040fe21"
        private const val BASE = "https://reserve.chaoxing.com"
        private const val OFFICE = "https://office.chaoxing.com"
        // 官方页面是 WebView 发起的（UA 里带 "wv"）。
        // 用桌面式 UA 提交，服务端在风控环节会认不出「这是页面请求」。
        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 7 Build/UQ1A; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"
    }

    /**
     * 全流程共用一个 client。
     *
     * 之前每次请求都 new 一个，cookie jar 也是新的 —— 取盐和提交落在两个会话里，
     * 服务端认为「页面已经关了」，提交恒报 303「页面停留过久」。
     * 现在固定一份 cookie jar，取盐 → 提交是同一条会话。
     */
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(XuexitongCookieJar(initialJson = cookieJson))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun client(): OkHttpClient = http

    private fun get(url: String, referer: String = "$BASE/"): String {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .header("Referer", referer)
            .build()
        client().newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return body
        }
    }

    private fun post(url: String, form: Map<String, String>, referer: String = "$BASE/"): String {
        val body = form.entries.joinToString("&") { (k, v) ->
            "$k=" + java.net.URLEncoder.encode(v, "UTF-8")
        }.toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType())
        val req = Request.Builder()
            .url(url)
            .post(body)
            .header("User-Agent", UA)
            .header("Referer", referer)
            // 页面上是 jQuery $.post，这几个头是它默认带的。
            // 少 X-Requested-With 时服务端会按「非页面请求」处理，
            // 提交恒报 303「页面停留过久」。
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", "https://reserve.chaoxing.com")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()
        client().newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return text
        }
    }

    // ── 只读 ─────────────────────────────────────────────────────

    /** 房间列表（当天） */
    suspend fun rooms(day: String): List<SeatRoom> = withContext(Dispatchers.IO) {
        val url = "$BASE/data/apps/seatengine/room/list" +
            "?cpage=1&pageSize=100&firstLevelName=&secondLevelName=&thirdLevelName=" +
            "&day=$day&deptIdEnc=$DEPT_ID_ENC&seatId=$SEAT_ID"
        val text = get(url)
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: error("返回不是 JSON")
        val list = root["data"]?.jsonObject?.get("seatRoomList")?.jsonArray ?: return@withContext emptyList()
        list.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            // 房间没有单一 name 字段，是「二楼 + 文学借阅区 + 三级分类」拼的
            val name = listOf("firstLevelName", "secondLevelName", "thirdLevelName")
                .mapNotNull { o[it]?.jsonPrimitive?.content?.trim()?.takeIf { t -> t.isNotEmpty() } }
                .joinToString(" · ")
            // 开放时间按当天星期取：mon/tues/wed/thur/fri/sat/sun
            val special = o["seatEngineSpecialTime"]?.jsonObject
            val dow = runCatching { java.time.LocalDate.parse(day).dayOfWeek.value }.getOrDefault(1)
            val key = listOf("mon", "tues", "wed", "thur", "fri", "sat", "sun")
                .getOrElse(dow - 1) { "mon" }
            val start = special?.get("${key}StartTime")?.jsonPrimitive?.content.orEmpty()
            val end = special?.get("${key}EndTime")?.jsonPrimitive?.content.orEmpty()
            SeatRoom(
                id = id,
                name = name.ifBlank { "区域 $id" },
                openText = if (start.isNotBlank() && end.isNotBlank()) "$start-$end" else "",
                capacity = o["capacity"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                available = -1,
            )
        }
    }

    /**
     * 选座页的完整数据：30 分钟切片 + 每格空位数 + 座位占用表。
     *
     * 占用表来自 room/info 的 groupedReservesMap（seatNum -> [{startTime,endTime}] 毫秒），
     * 有了它就能同时做两件事：给「约满的格子」置灰、给座位图画灰。
     */
    suspend fun dayPlan(roomId: String, day: String): DayPlan = withContext(Dispatchers.IO) {
        val text = post(
            "$BASE/data/apps/seatengine/room/info",
            mapOf("id" to roomId, "toDay" to day, "queryReserve" to "true"),
            referer = "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&seatId=$SEAT_ID",
        )
        runCatching { File(app.filesDir, "seat_info.json").writeText(text) }
        val data = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?.get("data")?.jsonObject ?: return@withContext DayPlan.EMPTY
        val roomObj = data["seatRoom"]?.jsonObject
        val cfg = data["seatConfig"]?.jsonObject
        val unit = cfg?.get("timeUnit")?.jsonPrimitive?.content?.toIntOrNull()?.takeIf { it > 0 } ?: 30
        val allowNow = cfg?.get("allowReserveNow")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val capacity = roomObj?.get("capacity")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val startSeat = roomObj?.get("startSeatNum")?.jsonPrimitive?.content?.toIntOrNull() ?: 1

        // 占用表
        val reserves = HashMap<Int, MutableList<Pair<Long, Long>>>()
        data["groupedReservesMap"]?.jsonObject?.forEach { (key, value) ->
            val seat = key.trim().toIntOrNull() ?: return@forEach
            val arr = runCatching { value.jsonArray }.getOrNull() ?: return@forEach
            arr.forEach { el ->
                val o = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                val s = o["startTime"]?.jsonPrimitive?.content?.toLongOrNull()
                val e = o["endTime"]?.jsonPrimitive?.content?.toLongOrNull()
                if (s != null && e != null) reserves.getOrPut(seat) { mutableListOf() }.add(s to e)
            }
        }

        // 座位级禁用：seatAttributes 里 isReserve==0 的座位不参与预约
        val disabled = HashSet<Int>()
        data["seatAttributes"]?.let { el ->
            runCatching { el.jsonArray }.getOrNull()?.forEach { item ->
                val o = runCatching { item.jsonObject }.getOrNull() ?: return@forEach
                val n = o["seatNum"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@forEach
                val ir = o["isReserve"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
                if (ir == 0) disabled.add(n)
            }
        }

        // 开放时间
        val dow = runCatching { java.time.LocalDate.parse(day).dayOfWeek.value }.getOrDefault(1)
        val key = listOf("mon", "tues", "wed", "thur", "fri", "sat", "sun").getOrElse(dow - 1) { "mon" }
        val special = roomObj?.get("seatEngineSpecialTime")?.jsonObject
        var startTxt = special?.get("${key}StartTime")?.jsonPrimitive?.content.orEmpty()
        var endTxt = special?.get("${key}EndTime")?.jsonPrimitive?.content.orEmpty()
        if (startTxt.isBlank() || endTxt.isBlank()) {
            startTxt = roomObj?.get("visitStartTime")?.jsonPrimitive?.content.orEmpty()
            endTxt = roomObj?.get("visitEndTime")?.jsonPrimitive?.content.orEmpty()
        }
        if (startTxt.length < 5 || endTxt.length < 5) return@withContext DayPlan.EMPTY

        // 暂停预约区间：seatEngineSpecialTime / commonTimeConfig 里的 <dow>PauseTimes
        val commonTime = cfg?.get("commonTimeConfig")?.jsonObject
        fun pausesOf(obj: JsonObject?): List<Pair<Int, Int>> {
            val el = obj?.get("${key}PauseTimes") ?: return emptyList()
            val arr = runCatching { el.jsonArray }.getOrNull() ?: return emptyList()
            return arr.mapNotNull { e ->
                val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
                val ss = o["startTime"]?.jsonPrimitive?.content.orEmpty()
                val ee = o["endTime"]?.jsonPrimitive?.content.orEmpty()
                if (ss.length < 5 || ee.length < 5) return@mapNotNull null
                (ss.substring(0, 2).toInt() * 60 + ss.substring(3, 5).toInt()) to
                    (ee.substring(0, 2).toInt() * 60 + ee.substring(3, 5).toInt())
            }
        }
        val pauseRanges = pausesOf(special).ifEmpty { pausesOf(commonTime) }

        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val date = runCatching { java.time.LocalDate.parse(day) }.getOrDefault(java.time.LocalDate.now())
        fun minOf(t: String) = t.substring(0, 2).toInt() * 60 + t.substring(3, 5).toInt()
        fun msAt(min: Int): Long =
            date.atStartOfDay(zone).plusMinutes(min.toLong()).toInstant().toEpochMilli()

        val nowMin = runCatching {
            val n = data["serverNow"]?.jsonPrimitive?.content?.toLong() ?: System.currentTimeMillis()
            val t = java.time.Instant.ofEpochMilli(n).atZone(zone)
            if (t.toLocalDate() == date) t.hour * 60 + t.minute else -1
        }.getOrDefault(-1)

        val s = minOf(startTxt)
        val e = minOf(endTxt)
        val slots = ArrayList<SeatSlot>()
        var cur = s
        while (cur + unit <= e) {
            val a = "%02d:%02d".format(cur / 60, cur % 60)
            val b = "%02d:%02d".format((cur + unit) / 60, (cur + unit) % 60)
            val past = if (nowMin < 0) false
            else if (allowNow <= 1) cur + unit <= nowMin
            else cur <= nowMin
            if (!past) {
                val sMs = msAt(cur)
                val eMs = msAt(cur + unit)
                // 只统计「可预约座位」里的占用；isReserve==0 的座位本来就不能约，
                // 既不算进容量，也不重复扣占用，否则「空 N 个」会虚高。
                val busy = reserves.count { (seat, list) ->
                    seat !in disabled && list.any { (bs, be) -> bs < eMs && be > sMs }
                }
                val paused = pauseRanges.any { (ps, pe) -> cur < pe && cur + unit > ps }
                val usable = (capacity - disabled.size).coerceAtLeast(0)
                slots += SeatSlot(a, b, (usable - busy).coerceAtLeast(0), paused)
            }
            cur += unit
        }
        DayPlan(slots, capacity, startSeat, reserves, disabled)
    }

    /**
     * 该房间当天真正的可预约时段。
     *
     * 页面（timeType=0）不是读 seatIntervalMap，而是拿房间当天的开放时间
     * 按 timeUnit（这所学校是 30 分钟）切片，再把已经过去的段落判灰。
     * 之前这里捞到的是整块开放区间（12:00-18:00），提交这种"大段"服务端不认，
     * 回的就是 303「页面停留过久」——它其实是"这个时段不合法"的泛化文案。
     */
    suspend fun slots(roomId: String, day: String): List<SeatInterval> = withContext(Dispatchers.IO) {
        val text = post(
            "$BASE/data/apps/seatengine/room/info",
            mapOf("id" to roomId, "toDay" to day, "queryReserve" to "true"),
            referer = "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&seatId=$SEAT_ID",
        )
        runCatching { File(app.filesDir, "seat_info.json").writeText(text) }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val data = root["data"]?.jsonObject ?: return@withContext emptyList()
        val roomObj = data["seatRoom"]?.jsonObject
        val cfg = data["seatConfig"]?.jsonObject
        val unit = cfg?.get("timeUnit")?.jsonPrimitive?.content?.toIntOrNull()?.takeIf { it > 0 } ?: 30
        val allowNow = cfg?.get("allowReserveNow")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val dow = runCatching { java.time.LocalDate.parse(day).dayOfWeek.value }.getOrDefault(1)
        val key = listOf("mon", "tues", "wed", "thur", "fri", "sat", "sun").getOrElse(dow - 1) { "mon" }
        val special = roomObj?.get("seatEngineSpecialTime")?.jsonObject
        var startTxt = special?.get("${key}StartTime")?.jsonPrimitive?.content.orEmpty()
        var endTxt = special?.get("${key}EndTime")?.jsonPrimitive?.content.orEmpty()
        if (startTxt.isBlank() || endTxt.isBlank()) {
            startTxt = roomObj?.get("visitStartTime")?.jsonPrimitive?.content.orEmpty()
            endTxt = roomObj?.get("visitEndTime")?.jsonPrimitive?.content.orEmpty()
        }
        if (startTxt.length < 5 || endTxt.length < 5) return@withContext emptyList()
        // 用服务端时间判断"过去"，手机时间偏了不会误判
        val commonTime2 = cfg?.get("commonTimeConfig")?.jsonObject
        fun pausesOf2(obj: JsonObject?): List<Pair<Int, Int>> {
            val el = obj?.get("${key}PauseTimes") ?: return emptyList()
            val arr = runCatching { el.jsonArray }.getOrNull() ?: return emptyList()
            return arr.mapNotNull { e ->
                val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
                val ss = o["startTime"]?.jsonPrimitive?.content.orEmpty()
                val ee = o["endTime"]?.jsonPrimitive?.content.orEmpty()
                if (ss.length < 5 || ee.length < 5) return@mapNotNull null
                (ss.substring(0, 2).toInt() * 60 + ss.substring(3, 5).toInt()) to
                    (ee.substring(0, 2).toInt() * 60 + ee.substring(3, 5).toInt())
            }
        }
        val pauseRanges2 = pausesOf2(special).ifEmpty { pausesOf2(commonTime2) }
        val nowMin = runCatching {
            val n = data["serverNow"]?.jsonPrimitive?.content?.toLong() ?: System.currentTimeMillis()
            val t = java.time.Instant.ofEpochMilli(n)
                .atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalTime()
            t.hour * 60 + t.minute
        }.getOrDefault(0)
        val s = startTxt.substring(0, 2).toInt() * 60 + startTxt.substring(3, 5).toInt()
        val e = endTxt.substring(0, 2).toInt() * 60 + endTxt.substring(3, 5).toInt()
        val out = ArrayList<SeatInterval>()
        var cur = s
        while (cur + unit <= e) {
            val a = "%02d:%02d".format(cur / 60, cur % 60)
            val b = "%02d:%02d".format((cur + unit) / 60, (cur + unit) % 60)
            // allowReserveNow<=1：可以选正在进行的时段；否则开始时间必须晚于现在
            val past = if (allowNow <= 1) cur + unit <= nowMin else cur <= nowMin
            val paused = pauseRanges2.any { (ps, pe) -> cur < pe && cur + unit > ps }
            if (!past && !paused) out += SeatInterval(a, b)
            cur += unit
        }
        out
    }

    /** 该房间当天的可预约时段（优先 30 分钟切片，取不到再退回旧解析） */
    suspend fun intervals(roomId: String, day: String): List<SeatInterval> = withContext(Dispatchers.IO) {
        val slotList = runCatching { dayPlan(roomId, day) }.getOrNull()
            ?.slots?.map { SeatInterval(it.start, it.end) }.orEmpty()
        if (slotList.isNotEmpty()) return@withContext slotList
        val text = post(
            "$BASE/data/apps/seatengine/room/info/switch",
            mapOf("id" to roomId, "toDay" to day),
        )
        parseIntervals(text)
    }

    /** 从任意 JSON 里捞 [startTime, endTime] 对，兜住不同版本的字段名 */
    private fun parseIntervals(text: String): List<SeatInterval> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val out = LinkedHashSet<SeatInterval>()
        fun walk(el: Any?) {
            when (el) {
                is JsonObject -> {
                    val start = el["startTime"]?.jsonPrimitive?.content
                    val end = el["endTime"]?.jsonPrimitive?.content
                    if (!start.isNullOrBlank() && !end.isNullOrBlank() &&
                        start.contains(":") && end.contains(":")
                    ) {
                        out += SeatInterval(trimTime(start), trimTime(end))
                    }
                    el.values.forEach { walk(it) }
                }
                is kotlinx.serialization.json.JsonArray -> el.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return out.sortedBy { it.start }
    }

    private fun trimTime(s: String): String = s.substring(0, 5)

    /** 某时段已被占用的座位号 */
    suspend fun usedSeatNums(
        roomId: String,
        start: String,
        end: String,
        day: String,
    ): Set<String> = withContext(Dispatchers.IO) {
        val url = "$BASE/data/apps/seatengine/getusedseatnums" +
            "?seatId=$SEAT_ID&roomId=$roomId&startTime=$start&endTime=$end&day=$day"
        val text = get(url)
        val nums = Regex(""""seatNum"\s*:\s*"?(\d+)"?""")
            .findAll(text).map { it.groupValues[1] }.toSet()
        // 有的版本直接返回数组 ["211","212"]，再兜一层
        if (nums.isNotEmpty()) nums else
            // 只认带引号的 1-3 位数字，避免把 13 位时间戳切碎后当座位号
            Regex("\"(\\d{1,3})\"").findAll(text)
                .map { it.groupValues[1] }
                .toSet()
    }

    /** 该座位当天已被占用的时段 */
    suspend fun usedTimes(roomId: String, seatNum: String, day: String): List<SeatInterval> =
        withContext(Dispatchers.IO) {
            val url = "$BASE/data/apps/seatengine/getusedtimes" +
                "?seatId=$SEAT_ID&roomId=$roomId&seatNum=$seatNum&day=$day"
            parseIntervals(get(url))
        }

    // ── 我的预约 / 签到 ───────────────────────────────────────────

    /** 一条预约记录；id 就是签到/退座/取消接口要的那个 id */
    data class MyReserve(
        val id: String,
        val seatNum: String,
        val roomId: String = "",
        val room: String,
        val startMs: Long,
        val endMs: Long,
        val status: Int,
    ) {
        /** 文案照官方预约记录页的 getStatusName */
        val statusText: String
            get() = when (status) {
                0, 9 -> "待履约"
                1 -> "使用中"
                2 -> "已完成"
                3 -> "暂离中"
                5 -> "被监督中"
                7 -> "已取消"
                4, 8 -> "违约"
                else -> "状态 $status"
            }
    }

    /**
     * 我的预约 / 当前预约。
     *
     * 参数是从「预约记录」页的 droploader 配置里抄的（Reqable 抓到的原文）：
     *   cpage=1 pageSize=10 type=-1 seatId=1416 seatIdEnc=6cf15a1ad040fe21 showQrCode=1
     * 之前一直空，就是缺 seatIdEnc；seatengine 那套会直接回「未查询到您所访问的应用」。
     */
    suspend fun myReserves(): List<MyReserve> = withContext(Dispatchers.IO) {
        val base = "$BASE/data/apps/seatengine/reservelist" +
            "?cpage=1&pageSize=20&type=-1&seatId=$SEAT_ID&seatIdEnc=$SEAT_ID_ENC&showQrCode=1"
        val text = runCatching { get(base) }.getOrNull().orEmpty()
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val arr = root?.get("data")?.jsonObject?.get("reserveList")?.jsonArray
        if (arr == null) return@withContext emptyList()
        arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            MyReserve(
                id = id,
                seatNum = o["seatNum"]?.jsonPrimitive?.content.orEmpty(),
                roomId = o["roomId"]?.jsonPrimitive?.content.orEmpty(),
                room = listOf("firstLevelName", "secondLevelName", "thirdLevelName")
                    .mapNotNull { o[it]?.jsonPrimitive?.content?.takeIf { v -> v.isNotBlank() } }
                    .joinToString(" · ")
                    .ifBlank { o["roomName"]?.jsonPrimitive?.content.orEmpty() },
                startMs = o["startTime"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                endMs = o["endTime"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                status = o["status"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            )
        }
    }

    /**
     * 签到 / 退座 / 暂离 / 取消。
     * action 取 sign、signback、leave、cancel，接口都是 GET ?id=预约id。
     */
    suspend fun seatAction(action: String, id: String): String = withContext(Dispatchers.IO) {
        // 真接口名（预约记录页原文）：cancel / signlongback（签退）/ signlongout（退座）
        val real = when (action) {
            "cancel" -> "cancel"
            "signlongback" -> "signlongback"   // 签退（结束使用）
            "signlongout" -> "signlongout"     // 退座（释放座位）
            "leave" -> "leave"                 // 暂离（临时离开，保留座位）
            "signback" -> "signlongout"        // 旧名兼容
            else -> action
        }
        val urls = listOf(
            "$BASE/data/apps/seatengine/$real?id=$id",
            "$BASE/data/apps/seat/$real?id=$id",
        )
        var msg = "请求失败"
        for (u in urls) {
            val text = runCatching { get(u) }.getOrNull() ?: continue
            runCatching { File(app.filesDir, "seat_$action.json").writeText(text) }
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
            val ok = root["success"]?.jsonPrimitive?.content == "true"
            msg = root["msg"]?.jsonPrimitive?.content.orEmpty()
                .ifBlank { if (ok) "成功" else "失败" }
            if (ok) return@withContext msg
        }
        msg
    }

    // ── 提交 ─────────────────────────────────────────────────────

    /**
     * 官方选座页在 reserve.chaoxing.com（页面 base 就是它），
     * office 的 /front/third/apps/seatengine/select 只是同一套 H5 的别名。
     * 盐和提交必须落在同一个域，否则服务端对不上页面会话 → 303。
     */
    private fun saltCandidates(roomId: String, day: String, seatNum: String): List<String> {
        val t = System.currentTimeMillis()
        return listOf(
            "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&backLevel=1&seatId=$SEAT_ID&fidEnc=$DEPT_ID_ENC&wfwEngineEnc=&_t=$t",
            "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&backLevel=1&seatId=$SEAT_ID&_t=$t",
            "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&seatNum=$seatNum&backLevel=1&seatId=$SEAT_ID&_t=$t",
            "$OFFICE/front/third/apps/seatengine/select?id=$roomId&day=$day&seatNum=$seatNum&backLevel=2&seatId=$SEAT_ID&fidEnc=$DEPT_ID_ENC&wfwEngineEnc=&_t=$t",
        )
    }

    /** select 页面里的盐；每次请求都会变 */
    private fun submitSalt(roomId: String, day: String, seatNum: String = ""): String {
        val log = StringBuilder()
        var reason: String? = null
        for (url in saltCandidates(roomId, day, seatNum)) {
            val html = runCatching { get(url, referer = "$BASE/") }.getOrElse {
                log.append("${System.currentTimeMillis()} err ${it.message} $url\n")
                ""
            }
            if (html.isNotBlank()) {
                val salt = Regex("""id="submit_enc"[^>]*value="([^"]*)"""")
                    .find(html)?.groupValues?.get(1)
                    ?: Regex("""submit_enc["']?\s*value=["']([^"']*)"""")
                        .find(html)?.groupValues?.get(1)
                runCatching {
                    File(app.filesDir, "seat_select.html").writeText(html)
                    File(app.filesDir, "seat_salt.txt").appendText(
                        "${System.currentTimeMillis()} z=${salt ?: "-"} $url\n",
                    )
                }
                if (!salt.isNullOrBlank()) {
                    lastSaltPage = url
                    return salt
                }
                reason = Regex("""data-msg="([^"]*)"""")
                    .find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            }
        }
        runCatching { File(app.filesDir, "seat_salt.txt").appendText(log.toString()) }
        error(reason ?: "选座页打不开（拿不到 submit_enc）")
    }


    private fun md5(s: String): String =


        MessageDigest.getInstance("MD5").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** 复刻 submitVerify.verifyParam */
    private fun sign(salt: String, params: Map<String, String>): String {
        // 顺序必须是「所有 [k=v] 依次拼接，盐放在最末尾」。
        // sv.js 的 switch('3|1|0|2|6|4|5') 决定了执行次序：
        //   case1 建数组 → case0 压入排序后的 [k=v] → case2 才压入 [salt] → case4 拼接 → case5 md5。
        // 盐放最前面算出来的 md5 对不上，服务端就把这次提交当成「页面会话对不上」，
        // 回的是那句泛化的 303「页面停留过久」。
        val sb = StringBuilder()
        params.toSortedMap().forEach { (k, v) -> sb.append("[$k=$v]") }
        sb.append("[$salt]")
        return md5(sb.toString())
    }

    /**
     * 选座页打开时先取一次盐，并且**这次请求建立的会话就是接下来提交用的会话**。
     *
     * 官方页面的顺序是：加载 select（服务端下发盐 + 记下这次页面会话）
     * → 用户选座 → 提交时用同一个盐。服务端拿盐反查「这个页面会话还在不在」，
     * 所以我们如果到提交那一刻才去要盐，拿到的是「刚打开的另一个页面」，
     * 服务端对不上座位的选择过程，就回 303「页面停留过久」。
     */
    suspend fun prepareSession(roomId: String, day: String): String? = withContext(Dispatchers.IO) {
        // 顺序照抄页面 mounted：配置 → 验证码类型 → 风控 → select（盐在最后，会话才连得上）
        runCatching { pageInfo(roomId, day) }
        runCatching { captchaType() }
        runCatching { riskCheck("$BASE/front/apps/seatengine/select?id=$roomId&day=$day&seatId=$SEAT_ID") }
        runCatching { submitSalt(roomId, day) }.getOrNull()
    }

    /**
     * 提交前的风控检查。
     *
     * 官方页面在 submit 之前一定会先 POST 一次
     * `data/apps/seat/risk/check/config {appType=2, appId=seatId}`，
     * 服务端据此记下「这一次操作的时间窗」，submit 时用
     * riskCheckBefore/AfterMilliSecond 校验当前时间是否还在窗内。
     * 不调这一下，submit 恒报 303「页面停留过久」。
     */
    private fun postDump(url: String, form: Map<String, String>, referer: String, tag: String): String {
        val text = post(url, form, referer)
        runCatching { File(app.filesDir, "seat_$tag.json").writeText(text) }
        return text
    }

    /** select 页面 HTML 里还有别的隐藏域（wyToken / securityVerify 之类），一并记下来 */
    private fun pageField(html: String, id: String): String =
        Regex("""id="$id"[^>]*value="([^"]*)"""").find(html)?.groupValues?.get(1).orEmpty()

    /**
     * 复刻页面 mounted 的顺序：
     * room/info(queryReserve=true) → captcha/type（若 securityVerify=1）→ risk/check/config → select
     * 少任何一个，服务端都认不出这次选座会话，submit 回 303「安全验证已超时」。
     */
    private fun pageInfo(roomId: String, day: String): String = postDump(
        "$BASE/data/apps/seatengine/room/info",
        mapOf("id" to roomId, "toDay" to day, "queryReserve" to "true"),
        "$BASE/front/apps/seatengine/select?id=$roomId&day=$day&seatId=$SEAT_ID",
        "info",
    )

    private fun captchaType() = postDump(
        "$BASE/data/apps/seat/captcha/type",
        mapOf("appType" to "2", "appId" to SEAT_ID),
        "$BASE/front/apps/seatengine/select?seatId=$SEAT_ID",
        "captcha",
    )

    private fun riskCheck(referer: String): String {
        val text = runCatching {
            postDump(
                "$OFFICE/data/apps/seat/risk/check/config",
                mapOf("appType" to "2", "appId" to SEAT_ID),
                referer,
                "risk",
            )
        }.getOrDefault("")
        lastRisk = text
        return text
    }


    private fun selectReferer(roomId: String, day: String, seatNum: String): String =
        lastSaltPage.ifBlank {
            "$BASE/front/apps/seatengine/select?id=$roomId&day=$day" +
                "&seatNum=$seatNum&backLevel=1&seatId=$SEAT_ID"
        }

    suspend fun submit(
        roomId: String,
        start: String,
        end: String,
        day: String,
        seatNum: String,
        /** 页面打开时取的盐；为空则现取 */
        salt: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val referer = selectReferer(roomId, day, seatNum)
            // 官方顺序：风控检查 → 取盐 → 提交
            riskCheck(referer)
            var lastMsg = ""
            // 盐有时效（服务端 303「页面停留过久」）。取到就用、失败立刻重取再试一次，
            // 不把这个问题丢给用户手动刷新。
            repeat(2) { attempt ->
                // 0：页面打开时的盐，一次一用，不重取（重复取盐会被服务端当成多次开页）
                // 1：被 303 打回才重新开一次页面拿新盐
                val usable = when (attempt) {
                    0 -> salt ?: submitSalt(roomId, day, seatNum)
                    else -> submitSalt(roomId, day, seatNum)
                }
                val params = linkedMapOf(
                    "roomId" to roomId,
                    "day" to day,
                    "startTime" to start,
                    "endTime" to end,
                    "seatNum" to seatNum,
                    "captcha" to "",
                    "wyToken" to "",
                    "wfwEngineEnc" to "",
                )
                val body = params + ("enc" to sign(usable, params))
                val form = body.entries.joinToString("&") { (k, v) ->
                    "$k=" + java.net.URLEncoder.encode(v, "UTF-8")
                }
                runCatching {
                    File(app.filesDir, "seat_submit_req.txt").writeText(
                        "attempt=$attempt\nurl=$BASE/data/apps/seatengine/submit\n" +
                            "referer=$referer\nsalt=$usable\nrisk=$lastRisk\nbody=$form\n",
                    )
                }
                val text = post("$BASE/data/apps/seatengine/submit", body, referer = referer)
                runCatching {
                    File(app.filesDir, "seat_last_submit.json").writeText(text)
                }
                val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                val ok = root?.get("success")?.jsonPrimitive?.content == "true"
                if (ok) return@runCatching "预约成功"
                lastMsg = root?.get("msg")?.jsonPrimitive?.content.orEmpty()
                    .ifBlank { text.take(200) }
                if (!lastMsg.contains("303") && !lastMsg.contains("超时")) {
                    return@runCatching lastMsg
                }
                // 303 是服务端对「这次提交不在可约时间窗内」的泛化文案。
                // 规则只有一条：每天 22:00 之后才放次日的号。
                if (attempt == 1) return@runCatching "这个时段现在约不了（服务端 303）：每天 22:00 之后才开放次日预约"
                if (attempt == 1) return@runCatching lastMsg
            }
            lastMsg
        }
    }

    /** 调试：把关键响应落盘，方便对齐字段 */
    suspend fun dumpDebug(day: String) = withContext(Dispatchers.IO) {
        val dir = File(app.filesDir, "seat_debug").apply { mkdirs() }
        runCatching { File(dir, "rooms.json").writeText(get(
            "$BASE/data/apps/seatengine/room/list?cpage=1&pageSize=100" +
                "&firstLevelName=&secondLevelName=&thirdLevelName=&day=$day" +
                "&deptIdEnc=$DEPT_ID_ENC&seatId=$SEAT_ID"
        )) }
        runCatching { File(dir, "switch.json").writeText(post(
            "$BASE/data/apps/seatengine/room/info/switch",
            mapOf("id" to "4276", "toDay" to day),
        )) }
        runCatching { File(dir, "grid.json").writeText(get(
            "$BASE/data/apps/seatengine/seatgrid/roomid?roomId=4276&fidEnc=$DEPT_ID_ENC"
        )) }
        dir.absolutePath
    }
}
