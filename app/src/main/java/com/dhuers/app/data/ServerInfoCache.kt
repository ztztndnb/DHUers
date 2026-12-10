package com.dhuers.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 「服务器」页的本地缓存。
 *
 * ── 为什么需要 ────────────────────────────────────────────────────
 * 那个页面要发三个网络请求（教务探测 / 读配置 / OCR 状态），
 * 每个都可能要几秒钟。之前的表现是：
 *
 *   · 刚打开 → 一片「未探测 / 待接入」
 *   · 过几秒 → 数据突然全冒出来
 *
 * 体验上很割裂。有这个缓存之后变成：
 *
 *   · 打开 → 立刻显示上次的数据（标「缓存」）
 *   · 后台刷新 → 数据更新后自动替换（标「实时」）
 *
 * 这样用户任何时候看到的都是有内容的状态，不会先空一片。
 *
 * ── 存什么 ────────────────────────────────────────────────────────
 * 只存**可再生的探测结果**，不存账号密码。
 * 用 JSON 文件，和项目里 ScorePollStatus 同一套做法。
 */
class ServerInfoCache(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "server_info_cache.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    data class Snapshot(
        /** 教务探测结果 */
        val probeOk: Boolean = false,
        val totalMs: Long = -1L,
        val dnsMs: Long = -1L,
        val tcpMs: Long = -1L,
        val tlsMs: Long = -1L,
        val ttfbMs: Long = -1L,
        val status: Int = 0,
        val bytes: Long = 0L,
        val server: String = "",
        val contentType: String = "",
        val hops: Int = 0,
        val probeBase: String = "",
        val probeError: String = "",

        /** 配置快照 */
        val urpBase: String = "",
        val urpCaptcha: String = "",
        val urpLogin: String = "",
        val urpScore: String = "",
        val urpSchedule: String = "",
        val ocrBase: String = "",
        val ocrTokenMasked: String = "",
        val ocrEnabled: Boolean = false,
        val ocrAvailable: Boolean = false,
        val ocrTimeout: Int = 0,
        val ocrMinConf: Double = 0.0,
        val ocrLastError: String = "",
        val pythonVersion: String = "",
        val cookieDir: String = "",
        val hasCookies: Boolean = false,
        val ttlMinutes: Int = 60,
        val timezone: String = "",
        val utcOffset: String = "",
        val nowLocal: String = "",
        val nowUtc: String = "",
        val configError: String = "",

        /** OCR 服务状态快照 */
        val ocrReachable: Boolean = false,
        val ocrHealthOk: Boolean = false,
        val ocrPool: String = "",
        val ocrSessions: Int = -1,
        val ocrSamples: Int = -1,
        val ocrHealthMs: Long = -1L,
        val ok4: Int = -1,
        val ok4Rate: Double = -1.0,
        val totalSamples: Int = -1,
        val autoAccuracy: Double = -1.0,
        val autoLabeled: Int = -1,
        val manualAccuracy: Double = -1.0,
        val manualLabeled: Int = -1,
        val samplesToday: Int = -1,
        val cpuPercent: Double? = null,
        val cpuLimitPercent: Double? = null,
        val memUsedMb: Double? = null,
        val memLimitMb: Double? = null,
        val diskUsedMb: Double? = null,
        val diskLimitMb: Double? = null,
        val netDownMb: Double? = null,
        val netUpMb: Double? = null,
        val uptimeSeconds: Double? = null,
        val perfAvailable: Boolean = false,
        val perfErr: String = "",
        val ocrServerTime: String = "",
        val ocrVersion: String = "",

        /** 写入时间（ms） */
        val savedAt: Long = 0L,
    ) {
        /** 有没有可展示的旧数据 */
        val hasAny: Boolean
            get() = savedAt > 0L &&
                (probeOk || urpBase.isNotBlank() || ocrReachable || totalMs > 0)

        fun toProbe(): UrpRepository.ServerProbe = UrpRepository.ServerProbe(
            ok = probeOk, totalMs = totalMs, dnsMs = dnsMs, tcpMs = tcpMs,
            tlsMs = tlsMs, ttfbMs = ttfbMs, status = status, bytes = bytes,
            server = server, contentType = contentType, hops = hops,
            base = probeBase, error = probeError,
        )

        fun toConfig(): UrpRepository.ServerConfig = UrpRepository.ServerConfig(
            urpBase = urpBase, urpCaptcha = urpCaptcha, urpLogin = urpLogin,
            urpScore = urpScore, urpSchedule = urpSchedule, ocrBase = ocrBase,
            ocrTokenMasked = ocrTokenMasked, ocrEnabled = ocrEnabled,
            ocrAvailable = ocrAvailable, ocrTimeout = ocrTimeout,
            ocrMinConf = ocrMinConf, ocrLastError = ocrLastError,
            pythonVersion = pythonVersion, cookieDir = cookieDir,
            hasCookies = hasCookies, ttlMinutes = ttlMinutes,
            timezone = timezone, utcOffset = utcOffset,
            nowLocal = nowLocal, nowUtc = nowUtc, error = configError,
        )

        fun toOcr(): UrpRepository.OcrStatus = UrpRepository.OcrStatus(
            ok = ocrHealthOk, reachable = ocrReachable, healthOk = ocrHealthOk,
            pool = ocrPool, sessions = ocrSessions, samples = ocrSamples,
            healthMs = ocrHealthMs,
            ok4 = ok4, ok4Rate = ok4Rate, totalSamples = totalSamples,
            autoAccuracy = autoAccuracy, autoLabeled = autoLabeled,
            manualAccuracy = manualAccuracy, manualLabeled = manualLabeled,
            samplesToday = samplesToday,
            cpuPercent = cpuPercent, cpuLimitPercent = cpuLimitPercent,
            memUsedMb = memUsedMb, memLimitMb = memLimitMb,
            diskUsedMb = diskUsedMb, diskLimitMb = diskLimitMb,
            netDownMb = netDownMb, netUpMb = netUpMb,
            uptimeSeconds = uptimeSeconds, perfAvailable = perfAvailable,
            perfErr = perfErr, base = ocrBase, tokenMasked = ocrTokenMasked,
            timeout = ocrTimeout, minConf = ocrMinConf, enabled = ocrEnabled,
            serverTime = ocrServerTime, version = ocrVersion,
        )
    }

    fun load(): Snapshot = runCatching {
        if (!file.exists()) return@runCatching Snapshot()
        json.decodeFromString<Snapshot>(file.readText())
    }.getOrDefault(Snapshot())

    fun save(s: Snapshot) = runCatching {
        file.writeText(json.encodeToString(s.copy(savedAt = System.currentTimeMillis())))
    }.let { }

    fun clear() = runCatching { file.delete() }.let { }
}
