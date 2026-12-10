package com.dhuers.app.data.kaoyan

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 择校画像的持久化。
 *
 * 为什么必须存：画像里「本科层次 / 专业 / 地区 / 倾向」是每次打开都要用的输入，
 * 不存的话刷新、切 Tab、杀进程后全丢，用户每次都要重填一遍——
 * 这是主人在真机上直接遇到的问题（「选择了之后不会缓存，刷新就没了」）。
 *
 * 存的是小的单对象 JSON，几十字节，读写都是一次文件操作，不需要 DataStore。
 */
class KaoyanProfileStore(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "kaoyan_profile.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Dto(
        val tier: String = "REGULAR",
        val major: String = "",
        val region: String = "",
        val acceptMath: Boolean = true,
        val crossMajor: Boolean = false,
        val minQuota: Int = 0,
        val ambition: String = "MATCH",
    )

    fun load(): KaoyanProfile = runCatching {
        if (!file.exists()) return KaoyanProfile()
        val d = json.decodeFromString(Dto.serializer(), file.readText())
        KaoyanProfile(
            // 层次名解析失败就回落普通院校，避免脏数据让 App 崩
            undergraduateTier = runCatching { SchoolTier.valueOf(d.tier) }
                .getOrDefault(SchoolTier.REGULAR),
            major = d.major,
            region = d.region,
            acceptMath = d.acceptMath,
            crossMajor = d.crossMajor,
            minQuota = d.minQuota,
            ambition = runCatching { Ambition.valueOf(d.ambition) }
                .getOrDefault(Ambition.MATCH),
        )
    }.getOrDefault(KaoyanProfile())

    fun save(p: KaoyanProfile) {
        runCatching {
            file.writeText(
                json.encodeToString(
                    Dto.serializer(),
                    Dto(
                        tier = p.undergraduateTier.name,
                        major = p.major,
                        region = p.region,
                        acceptMath = p.acceptMath,
                        crossMajor = p.crossMajor,
                        minQuota = p.minQuota,
                        ambition = p.ambition.name,
                    )
                )
            )
        }
    }
}
