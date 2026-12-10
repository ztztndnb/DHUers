package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 一天节假日。
 *
 * @param date yyyy-MM-dd
 * @param name 节日名；调休那天的名字是「春节前补班」这类
 * @param off  true = 法定放假；false = 调休上班（周末补班）
 */
@Serializable
data class HolidayDay(
    val date: String,
    val name: String,
    val off: Boolean,
)

/**
 * 国家法定节假日 + 调休。
 *
 * 数据源用 timor.tech 的公开接口（无 key、按年返回整年安排），
 * 拉到之后按年写进 files/holidays_<year>.json，之后优先读缓存：
 *   · 校园网/弱网时也能用上次的结果；
 *   · 同一年的数据不会每次进页面都重新请求。
 *
 * 接口结构（实测 2026）：
 *   {"code":0,"holiday":{"01-01":{"holiday":true,"name":"元旦","date":"2026-01-01"},
 *                        "01-04":{"holiday":false,"name":"元旦后补班","date":"2026-01-04"}}}
 */
object HolidayRepo {

    private val mem = mutableMapOf<Int, List<HolidayDay>>()
    private val json = Json { ignoreUnknownKeys = true }

    /** 只读缓存（内存 → 文件），不发网络请求。适合在组合里同步取一次 */
    fun cached(ctx: Context, year: Int): List<HolidayDay>? {
        mem[year]?.let { return it }
        val f = file(ctx, year)
        if (!f.exists()) return null
        return runCatching {
            json.decodeFromString<List<HolidayDay>>(f.readText())
        }.getOrNull()?.also { mem[year] = it }
    }

    /** 网络优先，失败回落缓存；两样都没有就返回空表（界面自己提示） */
    fun load(ctx: Context, year: Int, force: Boolean = false): List<HolidayDay> {
        if (!force) cached(ctx, year)?.let { return it }
        val fresh = runCatching { fetch(year) }.getOrNull()
        if (!fresh.isNullOrEmpty()) {
            mem[year] = fresh
            runCatching { file(ctx, year).writeText(json.encodeToString(fresh)) }
            return fresh
        }
        return cached(ctx, year).orEmpty()
    }

    private fun file(ctx: Context, year: Int) = File(ctx.filesDir, "holidays_$year.json")

    private fun fetch(year: Int): List<HolidayDay> {
        val conn = (URL("https://timor.tech/api/holiday/year/$year").openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode != 200) error("节假日接口 HTTP ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            if (root.optInt("code", -1) != 0) error(root.optString("msg", "节假日接口异常"))
            val h = root.optJSONObject("holiday") ?: return emptyList()
            val out = ArrayList<HolidayDay>(h.length())
            h.keys().forEach { key ->
                val o = h.optJSONObject(key) ?: return@forEach
                out += HolidayDay(
                    date = o.optString("date").ifBlank { "$year-$key" },
                    name = o.optString("name"),
                    off = o.optBoolean("holiday", false),
                )
            }
            return out.sortedBy { it.date }
        } finally {
            conn.disconnect()
        }
    }
}
