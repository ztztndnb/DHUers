package com.dhuers.app.ui.study

import android.content.Context
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

/**
 * 回家日期的「手动覆盖」存储。
 *
 * 存本地 JSON，key 是 epochDay（用天数而不是 "2026-11-22" 字符串，
 * 排序、比较都省事，也不受时区/格式影响）。
 *
 * 为什么单独一份文件而不是塞进 SettingsStore：
 * 会随时间不断增长的动态数据（每天一条）不适合放 DataStore 的键值里，
 * 读一次要把整个 preferences 解出来，越用越慢。
 */
class PickOverrideStore(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "pick_overrides.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** epochDay -> 0(ForcePick) / 1(ForceNoPick) */
    private val ser = MapSerializer(Long.serializer(), Int.serializer())

    fun load(): PickOverrideMap = runCatching {
        if (!file.exists()) return emptyMap()
        val raw = json.decodeFromString(ser, file.readText())
        raw.mapNotNull { (day, v) ->
            val kind = when (v) {
                0 -> PickOverride.ForcePick
                1 -> PickOverride.ForceNoPick
                else -> return@mapNotNull null
            }
            LocalDate.ofEpochDay(day) to kind
        }.toMap()
    }.getOrDefault(emptyMap())

    fun save(map: PickOverrideMap) {
        runCatching {
            val raw = map.entries.associate { (d, k) ->
                d.toEpochDay() to if (k == PickOverride.ForcePick) 0 else 1
            }
            file.writeText(json.encodeToString(ser, raw))
        }
    }

    /** 三态循环：跟随自动 → 强制可接 → 强制不可接 → 跟随自动 */
    fun cycle(current: PickOverride?): PickOverride? = when (current) {
        null -> PickOverride.ForcePick
        PickOverride.ForcePick -> PickOverride.ForceNoPick
        PickOverride.ForceNoPick -> null
    }
}

/**
 * 结合覆盖表判断某天到底能不能接。
 *
 * 覆盖优先于自动推算：主人手动标了就以手动为准。
 */
fun effectiveCanPick(date: LocalDate, overrides: PickOverrideMap): Boolean =
    when (overrides[date]) {
        PickOverride.ForcePick -> true
        PickOverride.ForceNoPick -> false
        null -> ShiftCycle.canPickUp(date)
    }
