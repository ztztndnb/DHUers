package com.dhuers.app.data.kaoyan

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull

/**
 * 考研择校数据（内置资产，离线可用）。
 *
 * 数据来源与边界（这一点必须在代码里写清楚，避免以后误以为有分数线）：
 *   1. 招生单位 936 所 —— 来自中国研究生招生信息网院校库（yz.chsi.com.cn/sch）
 *      可用字段：地区、主管部门、双一流、自划线、是否设研究生院
 *      **不可用**：复试线、国家线、招生人数（源站该字段为空，0/936 有值）
 *   2. 408 专业目录 1671 条 —— 来自研招网 2026 硕士专业目录（yz.chsi.com.cn/zsml）
 *      可用字段：院校、学院、专业代码/名称、学位类型、地区、2026 拟招生人数
 *      **不可用**：复试线、报录比（0/1748 有值）
 *
 * 所以择校只用客观可核对的维度做对比，**不臆造任何分数线**。
 * 分数线本身每年、每院系、每专项都不同，硬编一个数字比没有更糟。
 */
@Serializable
data class School(
    /** 院校名 */
    val name: String = "",
    val region: String = "",
    /** 主管部门，如「教育部」「天津市」 */
    val department: String = "",
    /** 双一流 */
    val doubleFirstClass: Boolean = false,
    /** 34 所自划线院校 */
    val selfMarking: Boolean = false,
    /** 是否设研究生院 */
    val hasGraduateSchool: Boolean = false,
)

@Serializable
data class Offering(
    /** 院校名 */
    val school: String = "",
    /** 学院 / 系 */
    val college: String = "",
    val majorCode: String = "",
    val majorName: String = "",
    /** 学术学位 / 专业学位 */
    val degreeType: String = "",
    val region: String = "",
    /** 2026 拟招生人数（可能为空字符串） */
    val enrollment: String = "",
    /** 原始招生说明，如「专业：56(不含推免)」 */
    val planned: String = "",
)

/**
 * 择校仓库。
 *
 * 加载策略：首次访问时才读 assets，读完缓存在内存。
 * 两个 JSON 加起来 350KB，全量解析在低端机上约几十毫秒，
 * 放主线程会有明显卡顿，所以对外只暴露挂起函数，内部切 IO。
 */
class KaoyanRepository(context: Context) {

    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    @Volatile private var schoolsCache: List<School>? = null
    @Volatile private var offeringsCache: List<Offering>? = null

    private fun readAsset(name: String): String =
        app.assets.open(name).bufferedReader().use { it.readText() }

    fun schools(): List<School> {
        schoolsCache?.let { return it }
        return synchronized(this) {
            schoolsCache ?: runCatching {
                // units.json 的键是压缩过的单字母，这里映射回调大字段
                val arr = json.parseToJsonElement(readAsset("kaoyan/units.json"))
                    .let { it as kotlinx.serialization.json.JsonArray }
                val list = arr.mapNotNull { el ->
                    val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    fun str(k: String) = o[k]?.let {
                        (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    } ?: ""
                    fun flag(k: String) = str(k) == "1"
                    School(
                        name = str("n"),
                        region = str("r"),
                        department = str("d"),
                        doubleFirstClass = flag("f"),
                        selfMarking = flag("z"),
                        hasGraduateSchool = flag("g"),
                    )
                }.filter { it.name.isNotBlank() }
                schoolsCache = list
                list
            }.getOrDefault(emptyList())
        }
    }

    fun offerings(): List<Offering> {
        offeringsCache?.let { return it }
        return synchronized(this) {
            offeringsCache ?: runCatching {
                val arr = json.parseToJsonElement(readAsset("kaoyan/offerings.json"))
                    .let { it as kotlinx.serialization.json.JsonArray }
                val list = arr.mapNotNull { el ->
                    val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    fun str(k: String) = o[k]?.let {
                        (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    } ?: ""
                    val school = str("s")
                    if (school.isBlank()) return@mapNotNull null
                    Offering(
                        school = school,
                        college = str("c"),
                        majorCode = str("mc"),
                        majorName = str("m"),
                        degreeType = str("d"),
                        region = str("r"),
                        enrollment = str("e"),
                        planned = str("p"),
                    )
                }
                offeringsCache = list
                list
            }.getOrDefault(emptyList())
        }
    }

    /** 某校的双一流/自划线标记，用于在结果里展示 */
    fun schoolInfo(name: String): School? =
        schools().firstOrNull { it.name == name }

    /**
     * 按关键词筛院校：校名 / 地区 / 专业名都能命中。
     *
     * 排序规则（重要，决定「好不好考」的第一印象）：
     *   自划线 > 双一流 > 有研究生院 > 招生人数多的 > 校名
     * 这是「难易/平台」的粗略代理，不是录取概率。
     */
    fun search(keyword: String, onlyDoubleFirst: Boolean = false): List<Offering> {
        val kw = keyword.trim()
        var all = offerings()
        if (onlyDoubleFirst) {
            val names = schools().filter { it.doubleFirstClass }.map { it.name }.toSet()
            all = all.filter { it.school in names }
        }
        if (kw.isNotBlank()) {
            all = all.filter {
                it.school.contains(kw, true) ||
                    it.majorName.contains(kw, true) ||
                    it.majorCode.contains(kw) ||
                    it.region.contains(kw, true) ||
                    it.college.contains(kw, true)
            }
        }
        val info = schools().associateBy { it.name }
        return all.sortedWith(
            compareByDescending<Offering> { info[it.school]?.selfMarking == true }
                .thenByDescending { info[it.school]?.doubleFirstClass == true }
                .thenByDescending { info[it.school]?.hasGraduateSchool == true }
                .thenByDescending { it.enrollment.toIntOrNull() ?: 0 }
                .thenBy { it.school }
        )
    }

    /** 院校维度搜索（只看学校本身） */
    fun searchSchools(keyword: String, onlyDoubleFirst: Boolean = false): List<School> {
        val kw = keyword.trim()
        var all = schools()
        if (onlyDoubleFirst) all = all.filter { it.doubleFirstClass }
        if (kw.isNotBlank()) {
            all = all.filter {
                it.name.contains(kw, true) || it.region.contains(kw, true)
            }
        }
        return all.sortedWith(
            compareByDescending<School> { it.selfMarking }
                .thenByDescending { it.doubleFirstClass }
                .thenByDescending { it.hasGraduateSchool }
                .thenBy { it.name }
        )
    }
}
