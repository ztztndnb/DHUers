package com.dhuers.app.data.kaoyan

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * 考研择校：推荐引擎。
 *
 * 本文件是照着参考实现（cn.edu.qau.timetable v3.4.2 的
 * core/kaoyan/RecommendEngine.kt）移植的，阈值、权重、评分维度都保持一致，
 * 这样两边的推荐结果可对齐。
 *
 * ★ 关于数据来源的诚实说明：
 *   内置 schools.json 的每条都自带 note 字段「示例数据，分数线与招生计划以研招网
 *   和院校研究生院公告为准」。也就是说 scoreLast/scorePrev/quota/applicants 这些数字
 *   **未经官方逐条核实**。所以：
 *     - 界面必须显示这条提示，不能让人当成官方分数线
 *     - 推荐只作「筛掉明显不合适的」用，不作为报考依据
 *   真要用时，把 schools.json 换成官方数据即可，算法不用改。
 */

/** 院校层次与权重（原实现同值） */
enum class SchoolTier(val label: String, val weight: Int) {
    C9("C9 / 顶尖", 100),
    PROJECT_985("985", 85),
    PROJECT_211("211", 70),
    DOUBLE_FIRST_CLASS("双一流", 60),
    REGULAR("普通院校", 40);

    companion object {
        fun fromName(raw: String): SchoolTier {
            val s = raw.trim()
            return when {
                s.contains("C9") -> C9
                s.contains("985") -> PROJECT_985
                s.contains("211") -> PROJECT_211
                s.contains("双一流") -> DOUBLE_FIRST_CLASS
                else -> REGULAR
            }
        }
    }
}

/** 冲刺 / 稳妥 / 保底 */
enum class Ambition(val label: String, val hint: String) {
    REACH("冲刺", "比自己当前水平高一些，值得一冲"),
    MATCH("稳妥", "和当前水平相当，正常发挥就能上"),
    SAFE("保底", "明显低于当前水平，用来兜底"),
}

/** 一条择校记录 */
data class SchoolItem(
    val id: String,
    val name: String,
    val province: String,
    val city: String,
    val tierRaw: String,
    val majorCode: String,
    val majorName: String,
    val scoreLast: Int,
    val scorePrev: Int,
    val quota: Int,
    val applicants: Int,
    val mathRequired: Boolean,
    val tags: String,
) {
    val tier: SchoolTier get() = SchoolTier.fromName(tierRaw)

    /** 两年分数均值，缺一年就用有的那年（原实现 averageScore 同逻辑） */
    val averageScore: Int
        get() {
            val vals = listOf(scoreLast, scorePrev).filter { it > 0 }
            return if (vals.isEmpty()) 0 else vals.sum() / vals.size
        }

    /** 报录比，无报考数据时为 0 */
    val admitRatio: Double
        get() = if (quota > 0 && applicants > 0) applicants.toDouble() / quota else 0.0

    val tagList: List<String>
        get() = tags.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
}

/** 用户画像 */
data class KaoyanProfile(
    /** 本科层次，决定「能不能够得上」 */
    val undergraduateTier: SchoolTier = SchoolTier.REGULAR,
    /** 意向专业关键词，空表示不限 */
    val major: String = "",
    /** 意向地区，空表示不限 */
    val region: String = "",
    /** 是否接受考数学 */
    val acceptMath: Boolean = true,
    /** 是否跨考（跨考时更保守） */
    val crossMajor: Boolean = false,
    /** 最低招生名额要求，0 表示不限 */
    val minQuota: Int = 0,
    /** 期望倾向：用来给「想冲」的用户放宽层次跨度惩罚 */
    val ambition: Ambition = Ambition.MATCH,
)

/** 评分结果 */
data class SchoolScore(
    val score: Int,
    val reasons: List<String>,
    val warnings: List<String>,
)

data class Recommendation(
    val tier: Ambition,
    val school: SchoolItem,
    val score: SchoolScore,
)

/**
 * 推荐引擎。阈值与原实现一致：
 *   MATCH_THRESHOLD = 38, REACH_THRESHOLD = 55
 */
object RecommendEngine {

    const val MATCH_THRESHOLD = 38
    const val REACH_THRESHOLD = 55

    private val CANONICAL_ORDER = listOf(Ambition.REACH, Ambition.MATCH, Ambition.SAFE)

    /** 主入口：返回按 冲刺/稳妥/保底 分组的有序列表 */
    fun recommend(
        profile: KaoyanProfile,
        schools: List<SchoolItem>,
        limit: Int = 60,
    ): List<Recommendation> {
        val scored = schools.map { s ->
            val sc = score(profile, s)
            Recommendation(tierOf(profile, s, sc.score), s, sc)
        }
        return scored
            .sortedWith(
                compareBy<Recommendation> { CANONICAL_ORDER.indexOf(it.tier) }
                    .thenByDescending { it.score.score }
            )
            .take(limit)
    }

    /**
     * 分档判定（与原实现逐行对应）：
     *
     *   若 分数 < 55 或 学校层次不高于本科层次：
     *       分数 >= 38 → 稳妥，否则 → 保底
     *   否则 → 冲刺
     */
    fun tierOf(profile: KaoyanProfile, school: SchoolItem, score: Int): Ambition {
        val aboveUndergraduate = school.tier.weight > profile.undergraduateTier.weight
        if (score < REACH_THRESHOLD || !aboveUndergraduate) {
            return if (score >= MATCH_THRESHOLD) Ambition.MATCH else Ambition.SAFE
        }
        return Ambition.REACH
    }

    /**
     * 评分：从 50 分基准出发，按维度加减，最后夹到 0..100。
     *
     * 维度与加减分（与原实现一致）：
     *   专业对口 / 地区 / 层次跨度 / 数学 / 名额 / 报录比
     */
    fun score(profile: KaoyanProfile, school: SchoolItem): SchoolScore {
        val reasons = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var total = 50

        // ── 专业
        if (profile.major.isNotBlank()) {
            val hit = school.majorName.contains(profile.major, true) ||
                school.majorCode.startsWith(profile.major)
            if (hit) {
                total += 15
                reasons.add("专业对口")
            } else {
                total -= 20
                warnings.add("专业不对口")
            }
        }

        // ── 地区
        if (profile.region.isNotBlank()) {
            val hit = school.province.contains(profile.region, true) ||
                school.city.contains(profile.region, true)
            if (hit) {
                total += 10
                reasons.add("位于意向地区")
            } else {
                total -= 10
                warnings.add("不在意向地区")
            }
        } else {
            reasons.add("地区不限")
        }

        // ── 层次跨度：这是「冲/稳/保」判断的核心
        val gap = school.tier.weight - profile.undergraduateTier.weight
        when (profile.ambition) {
            Ambition.REACH -> when {
                gap < 0 -> { total -= 12; warnings.add("想冲刺却报了层次更低的院校") }
                gap <= 15 -> { total -= 5; warnings.add("跨度偏小，可再往上够一够") }
                gap <= 45 -> { total += 8; reasons.add("层次跨度符合冲刺预期") }
                else -> { total -= 12; warnings.add("跨度太大，风险偏高") }
            }
            Ambition.SAFE -> when {
                gap <= -30 -> { total += 10; reasons.add("层次更低的院校，适合保底") }
                gap <= 0 -> { total += 5; reasons.add("层次相当") }
                else -> { total -= 15; warnings.add("这所院校对保底来说偏高") }
            }
            Ambition.MATCH -> when {
                gap in -15..15 -> { total += 10; reasons.add("层次相当，跨度合理") }
                gap in 16..35 -> { total -= 5; warnings.add("略有挑战") }
                gap > 35 -> { total -= 12; warnings.add("跨度较大") }
                else -> { total += 6; reasons.add("相对稳妥") }
            }
        }

        // ── 数学
        if (!profile.acceptMath && school.mathRequired) {
            total -= 20
            warnings.add("该专业需要考数学")
        }

        // ── 招生名额
        if (school.quota <= 0) {
            total -= 12
            warnings.add("招生人数未收录")
        } else if (profile.minQuota > 0 && school.quota < profile.minQuota) {
            total -= 12
            warnings.add("招生人数低于期望")
        } else if (school.quota >= 30) {
            total += 8
            reasons.add("招生规模较大")
        }

        // ── 报录比
        val ratio = school.admitRatio
        if (ratio > 0) {
            when {
                ratio <= 3.0 -> { total += 10; reasons.add("报录比友好") }
                ratio >= 6.0 -> { total -= 10; warnings.add("报录比偏高") }
            }
        }

        return SchoolScore(total.coerceIn(0, 100), reasons, warnings)
    }
}

/**
 * 择校数据仓库：读 assets/kaoyan/schools.json。
 *
 * 与旧的 KaoyanRepository 并存：旧的那份是研招网真实院校库（936 所，可核对），
 * 这份是带分数的示例数据集（870 条）。两份用途不同，不合并。
 */
class SchoolScoreRepository(context: Context) {

    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cache: List<SchoolItem>? = null

    fun all(): List<SchoolItem> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: runCatching {
                val text = app.assets.open("kaoyan/schools.json")
                    .bufferedReader().use { it.readText() }
                val arr = json.parseToJsonElement(text) as JsonArray
                val list = arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull ?: ""
                    fun i(k: String) = s(k).toIntOrNull() ?: 0
                    val name = s("s")
                    if (name.isBlank()) return@mapNotNull null
                    SchoolItem(
                        id = s("i"),
                        name = name,
                        province = s("p"),
                        city = s("c"),
                        tierRaw = s("t"),
                        majorCode = s("mc"),
                        majorName = s("m"),
                        scoreLast = i("sl"),
                        scorePrev = i("sp"),
                        quota = i("q"),
                        applicants = i("a"),
                        mathRequired = s("mt") == "1",
                        tags = s("tg"),
                    )
                }
                cache = list
                list
            }.getOrDefault(emptyList())
        }
    }

    /** 去重后的专业名列表，用于「专业选择器」 */
    fun majorNames(): List<String> =
        all().map { it.majorName }.filter { it.isNotBlank() }.distinct().sorted()

    /** 去重后的省份列表 */
    fun provinces(): List<String> =
        all().map { it.province }.filter { it.isNotBlank() }.distinct()
            .sortedWith(compareBy({ it != "山东" }, { it }))

    /**
     * 简单文本搜索（不走推荐引擎的那种原始检索）。
     * 排序：层次高的在前，同层次按名额多的在前。
     */
    fun search(keyword: String, tier: SchoolTier? = null, province: String = ""): List<SchoolItem> {
        var list = all()
        if (tier != null) list = list.filter { it.tier == tier }
        if (province.isNotBlank()) list = list.filter { it.province == province }
        if (keyword.isNotBlank()) {
            list = list.filter {
                it.name.contains(keyword, true) ||
                    it.majorName.contains(keyword, true) ||
                    it.majorCode.startsWith(keyword) ||
                    it.province.contains(keyword, true)
            }
        }
        return list.sortedWith(
            compareByDescending<SchoolItem> { it.tier.weight }
                .thenByDescending { it.quota }
                .thenBy { it.name }
        )
    }
}
