package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 电费余额的历史采样。
 *
 * ── 为什么自己要记 ────────────────────────────────────────────────
 * 学校接口只给「此刻余额」，没有按天的账单。想看趋势、想知道
 * 「按这个速度还能用几天」，只能自己每次刷新时记一条，攒出曲线。
 *
 * 一天只留最后一条（同一天多次刷新不重复占位），保留 30 天。
 */
@Serializable
data class PowerPoint(
    /** 采样时间（epoch millis） */
    val at: Long = 0L,
    /** 余额（度） */
    val kwh: Double = 0.0,
)

@Serializable
data class PowerHistory(val points: List<PowerPoint> = emptyList())

/**
 * 两套系统分开记：
 *
 *   light  照明电费，单位「度」，接口给电池电量（battery）
 *   air    空调电费，单位「元」，另一套 hfopte 系统给的余额
 *
 * 单位不同、尺度不同（度 0~200，元 0~500），不能混进一条曲线，
 * 所以两个 series 各写各的文件，互不影响。
 */
class PowerHistoryStore(context: Context, series: String = LIGHT) {

    private val file = File(
        context.applicationContext.filesDir,
        // 照明沿用老文件，已经采到的点不丢
        if (series == LIGHT) "power_history.json" else "power_history_$series.json",
    )
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    companion object {
        const val LIGHT = "light"
        const val AIR = "air"

        /** 30 天 * 24h */
        private const val KEEP_MS = 30L * 24 * 3600_000L
    }

    @Synchronized
    fun load(): List<PowerPoint> {
        if (!file.exists()) return emptyList()
        val all = runCatching {
            json.decodeFromString<PowerHistory>(file.readText()).points
        }.getOrDefault(emptyList())
        val cutoff = System.currentTimeMillis() - KEEP_MS
        return all.filter { it.at >= cutoff }.sortedBy { it.at }
    }

    /** 记一条；同一天已有记录就覆盖成最新的那个值 */
    @Synchronized
    fun record(kwh: Double) {
        if (kwh < 0 || kwh.isNaN() || kwh.isInfinite()) return
        val now = System.currentTimeMillis()
        val dayStart = now - now % 86_400_000L
        val kept = load().filter { it.at < dayStart }
        val next = kept + PowerPoint(now, kwh)
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(PowerHistory(next)))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(PowerHistory(next)))
                tmp.delete()
            }
        }
    }

    /** 相邻两点的日均消耗（正数=在用电，负数=充过值） */
    fun dailyRates(): List<Pair<Long, Double>> {
        val pts = load()
        if (pts.size < 2) return emptyList()
        return pts.zipWithNext().mapNotNull { (a, b) ->
            val days = (b.at - a.at) / 86_400_000.0
            if (days <= 0.0) null else b.at to ((a.kwh - b.kwh) / days)
        }
    }

    /** 按最近 7 天的日均消耗估算还能用几天；数据不足返回 null */
    fun daysLeft(): Double? {
        val pts = load()
        if (pts.size < 2) return null
        val rates = dailyRates().filter { it.second > 0.01 }
        if (rates.isEmpty()) return null
        val avg = rates.takeLast(7).map { it.second }.average()
        if (avg <= 0.01) return null
        return pts.last().kwh / avg
    }
}
