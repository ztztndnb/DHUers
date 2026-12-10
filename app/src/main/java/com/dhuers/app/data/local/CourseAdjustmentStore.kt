package com.dhuers.app.data.local

import android.content.Context
import com.dhuers.app.data.model.CourseAdjustment
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 调课 / 停课规则的本地存储。
 *
 * 存在 App 私有 filesDir 下的独立 JSON，不走 DataStore，也不进教务缓存：
 *
 *  · 不进教务缓存 —— 缓存每次同步全量覆盖，写进去等于白写；
 *  · 不走 DataStore —— 这类规则会随学期积累，条目数量和结构都可能变，
 *    独立文件更好迁移，出问题也能直接删掉重置。
 */
class CourseAdjustmentStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "course_adjustments.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(CourseAdjustment.serializer())

    fun load(): List<CourseAdjustment> = runCatching {
        if (!file.exists()) return emptyList()
        json.decodeFromString(serializer, file.readText())
    }.getOrDefault(emptyList())

    fun save(list: List<CourseAdjustment>) {
        runCatching {
            if (list.isEmpty()) {
                file.delete()
            } else {
                file.writeText(json.encodeToString(serializer, list))
            }
        }
    }

    /**
     * 新增或替换一条规则。
     *
     * 判重维度：同一门课 + 同一周 + 同一种动作。
     *   · 同一周对同一门课再设一次停课 → 覆盖（不叠加）
     *   · 同一周对同一门课再设一次调课 → 覆盖（改主意换地点/时间）
     *   · 停课和调课可以同时存在（先调一次，后又决定停掉，后者优先）
     */
    fun upsert(item: CourseAdjustment) {
        val cur = load()
        val next = cur.filterNot {
            it.courseKey == item.courseKey && it.week == item.week && it.kind == item.kind
        } + item
        save(next)
    }

    fun remove(item: CourseAdjustment) {
        save(load().filterNot {
            it.courseKey == item.courseKey && it.week == item.week && it.kind == item.kind
        })
    }

    /** 某门课的全部调整（用于详情页展示「这门课有哪些周被调整过」）。 */
    fun forCourse(courseKey: String): List<CourseAdjustment> =
        load().filter { it.courseKey == courseKey }.sortedBy { it.week }

    /** 某一周生效的全部调整。 */
    fun forWeek(week: Int): List<CourseAdjustment> =
        load().filter { it.week == week }

    fun clear() {
        runCatching { file.delete() }
    }
}
