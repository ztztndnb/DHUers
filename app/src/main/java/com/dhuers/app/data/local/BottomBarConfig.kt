package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 底栏（Tab Bar）的可配置项。
 *
 * ── 为什么需要 ────────────────────────────────────────────────────
 * 底栏 5 个 tab 固定写死，用户既不能换顺序也不能隐藏不用的（比如不洗澡就不用 U净）。
 * 这里让「顺序」和「显隐」变成用户可编辑的数据。
 *
 * ── 关键设计：id 与位置分离 ──────────────────────────────────────
 * 每个 tab 有稳定的 [TabId]，页面内容由 id 决定（`when(tab)` 分支不变）；
 * 用户调整的是 id 的**排列顺序**和**是否显示**。
 *
 *   这样 MainScaffold 里 `when (state.selectedTab)` 一行都不用改，
 *   也不会因为用户拖了一下就串页。
 *
 * ── 存储 ──────────────────────────────────────────────────────────
 * 单个 JSON 文件（和 ScorePollStatus、ServerInfoCache 同一套做法）。
 * 只存 id 的排列，不存任何业务数据。
 */
@Serializable
data class BottomBarConfig(
    /** 当前显示的 tab，按用户排定的顺序 */
    val visible: List<String> = DEFAULT_VISIBLE,
    /** 被隐藏的 tab，保留原始顺序，供候选区展示 */
    val hidden: List<String> = emptyList(),
    /**
     * 配置结构版本。
     *
     * 0（缺省）= 改造前的存盘。加载时做一次「首页前移」迁移，
     * 迁完置 1，之后不再动用户自己排好的顺序。
     */
    val schema: Int = 0,
) {
    companion object {
        /**
         * 原始 5 个 tab 的默认顺序（与 MainScaffold.TabDefs 对齐）。
         *
         * 「首页」（原日程）排在第一位：它是打开 App 第一眼要看的今日安排，
         * 课表退到第二位，点一下就到，但不再抢占首屏。
         */
        val DEFAULT_VISIBLE = listOf(
            TabId.SCHEDULE, TabId.COURSE, TabId.UJING, TabId.STUDY, TabId.PROFILE,
        )

        /** 改造前的默认顺序，仅用于迁移判定 */
        private val LEGACY_VISIBLE = listOf(
            TabId.COURSE, TabId.SCHEDULE, TabId.UJING, TabId.STUDY, TabId.PROFILE,
        )

        /** 最少保留几个：只剩 1 个时底栏失去意义，也撑不满宽度 */
        const val MIN_VISIBLE = 2
    }

    /**
     * 一次性迁移：把「首页」挪到课表前面。
     *
     * 只交换相邻的这两个 id，其余顺序与显隐原样保留 ——
     * 用户可能已经把 U净 藏了、把学习拖到第三位，不能整份重置。
     * schema >= 1 时直接返回 this，改过的顺序不会被再次搬动。
     */
    fun migrated(): BottomBarConfig {
        if (schema >= 1) return this
        val i = visible.indexOf(TabId.SCHEDULE)
        val j = visible.indexOf(TabId.COURSE)
        val next = if (i >= 0 && j >= 0 && i > j) {
            visible.toMutableList().also {
                it.removeAt(i)
                it.add(j, TabId.SCHEDULE)
            }
        } else {
            visible
        }
        // 用户从没动过配置（与旧默认完全一致）时，顺手补上后来可能新增的默认项
        val vis = if (visible == LEGACY_VISIBLE) DEFAULT_VISIBLE else next
        return copy(visible = vis, schema = 1)
    }

    /**
     * 修正非法配置。
     *
     * 处理三种情况：
     *   1. 出现未知 id（版本升级后旧配置里有已删除的 tab）→ 丢弃
     *   2. 有重复 id → 去重，保留第一次出现的位置
     *   3. visible 少于 [MIN_VISIBLE] → 从 hidden 或默认顺序补齐
     */
    fun sanitized(): BottomBarConfig {
        val seen = HashSet<String>()
        val vis = visible.filter { it in TabId.ALL && seen.add(it) }.toMutableList()
        val hid = hidden.filter { it in TabId.ALL && seen.add(it) }

        if (vis.size < MIN_VISIBLE) {
            // 先从 hidden 补，再按默认顺序补
            for (id in (hid + DEFAULT_VISIBLE)) {
                if (vis.size >= MIN_VISIBLE) break
                if (id !in vis) vis += id
            }
        }
        // 保留用户在候选区排好的顺序，再补齐缺漏的默认项
        val hidFinal = hid.filter { it !in vis } + DEFAULT_VISIBLE.filter { it !in vis }
        return BottomBarConfig(vis, hidFinal.distinct(), schema)
    }

    /** id 当前所在位置：visible 里返回下标，hidden 里返回 -1 */
    fun positionOf(id: String): Int = visible.indexOf(id)

    fun isVisible(id: String): Boolean = id in visible
}

/** 底栏 tab 的稳定标识。增删 tab 时同步改这里与 MainScaffold.TabDefs。 */
object TabId {
    const val COURSE = "course"      // 课程（课表）
    const val SCHEDULE = "schedule"  // 日程
    const val UJING = "ujing"        // U净
    const val STUDY = "study"        // 学习
    const val PROFILE = "profile"    // 我的

    val ALL = listOf(COURSE, SCHEDULE, UJING, STUDY, PROFILE)

    /** 展示名，与 MainScaffold.TabDefs 的 label 一致 */
    fun label(id: String): String = when (id) {
        COURSE -> "课程"
        // 「日程」原本是今日时间轴，内容已经不止课程：天气、常用应用、今日安排都在这里，
        // 改名首页更贴实际用途，也不再和「课程」两个字撞在一起。
        SCHEDULE -> "首页"
        UJING -> "U净"
        STUDY -> "学习"
        PROFILE -> "我的"
        else -> id
    }
}

/** 底栏配置的本地存储 */
class BottomBarStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "bottom_bar_config.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun load(): BottomBarConfig {
        if (!file.exists()) return BottomBarConfig(schema = 1).sanitized()
        val loaded = runCatching {
            json.decodeFromString<BottomBarConfig>(file.readText())
        }.getOrElse { BottomBarConfig(schema = 1) }
        // 老配置先迁移（首页前移），再净化；迁移过就立刻落盘，下次不再算
        val fixed = loaded.migrated().sanitized()
        if (fixed != loaded) save(fixed)
        return fixed
    }

    @Synchronized
    fun save(config: BottomBarConfig): BottomBarConfig {
        val fixed = config.sanitized()
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(fixed))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(fixed))
                tmp.delete()
            }
        }
        return fixed
    }
}
