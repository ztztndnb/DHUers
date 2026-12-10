package com.dhuers.app.data.local

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 闹钟列表的本地状态（唯一可信来源）。
 *
 * ── 为什么必须本地记，不能每次去问系统 ────────────────────────────
 * 前几版一直在「查系统时钟 → 渲染」这条路上摔跤，两个致命问题：
 *
 *  ① **慢**：每次查都要 `su -c content query`，实测单次 0.5–2 秒，
 *     查两个 label 就是两三秒。用户点一下删除，要等好几秒才看到变化，
 *     表现就是「刷新好多次才有反应」。
 *
 *  ② **不可信**：自动闹钟的机制是「只建最近那一天的一条」，
 *     未来 7 天里其余日期只是预测、系统里根本不存在。
 *     用「系统里有没有」反推「是否被删」必然全错。
 *
 * 所以改成：**本地文件就是事实**。
 *   · 用户删某天 → 这里记一笔 skip
 *   · 用户加一条 → 这里记一笔 manual
 *   · 渲染列表 → 直接读这份文件，不查系统
 *   · 系统那边只负责「真去建闹钟」，失败了也不影响列表显示
 *
 * ── 文件格式 ──────────────────────────────────────────────────────
 * filesDir/alarm_state.txt，一行一条，用 `|` 分隔：
 *
 *   skip|2026-11-30          这天不要自动闹钟
 *   skipdow|MONDAY           以后每周一都不要自动闹钟
 *   manual|2026-11-28T07:00  手动加的一条
 *
 * 纯文本、可手工检查、坏了大不了删掉重来。
 */
class AlarmListStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "alarm_state.txt")

    /** 一条手动闹钟。 */
    data class Manual(
        val at: LocalDateTime,
    )

    data class State(
        /** 被用户删掉自动闹钟的日期 */
        val skipped: Set<LocalDate> = emptySet(),
        /** 被用户关掉的星期几（「以后每周一都不设」） */
        val skippedDows: Set<java.time.DayOfWeek> = emptySet(),
        /** 用户手动加的闹钟 */
        val manual: List<LocalDateTime> = emptyList(),
    )

    fun load(): State = runCatching {
        if (!file.exists()) return State()
        val skipped = mutableSetOf<LocalDate>()
        val skippedDows = mutableSetOf<java.time.DayOfWeek>()
        val manual = mutableListOf<LocalDateTime>()
        file.readLines().forEach { line ->
            val t = line.trim()
            if (t.isEmpty()) return@forEach
            val parts = t.split("|", limit = 2)
            if (parts.size != 2) return@forEach
            when (parts[0]) {
                "skip" -> runCatching { LocalDate.parse(parts[1]) }
                    .getOrNull()?.let { skipped += it }
                "skipdow" -> runCatching { java.time.DayOfWeek.valueOf(parts[1].trim()) }
                    .getOrNull()?.let { skippedDows += it }
                "manual" -> runCatching { LocalDateTime.parse(parts[1]) }
                    .getOrNull()?.let { manual += it }
            }
        }
        State(skipped, skippedDows, manual.distinct().sorted())
    }.getOrDefault(State())

    private fun save(s: State) {
        runCatching {
            if (s.skipped.isEmpty() && s.skippedDows.isEmpty() && s.manual.isEmpty()) {
                file.delete()
                return
            }
            val sb = StringBuilder()
            s.skipped.sorted().forEach { sb.append("skip|").append(it).append('\n') }
            s.skippedDows.sortedBy { it.value }
                .forEach { sb.append("skipdow|").append(it.name).append('\n') }
            s.manual.sorted().forEach { sb.append("manual|").append(it).append('\n') }
            file.writeText(sb.toString())
        }
    }

    /** 用户删了某天的自动闹钟。 */
    fun skip(date: LocalDate): State {
        val cur = load()
        val next = cur.copy(skipped = cur.skipped + date)
        save(next)
        return next
    }

    /** 用户点「还原」，撤销这一天的删除。 */
    fun unskip(date: LocalDate): State {
        val cur = load()
        val next = cur.copy(skipped = cur.skipped - date)
        save(next)
        return next
    }

    /**
     * 用户点了「以后每周X都不设」。
     *
     * ★ 同时把这一天的 skip 记录清掉：已经是整列关闭了，
     *   再留一条按日期的记录只会让弹窗里那行同时显示两种状态。
     */
    fun skipDow(dow: java.time.DayOfWeek): State {
        val cur = load()
        val next = cur.copy(
            skippedDows = cur.skippedDows + dow,
            skipped = cur.skipped.filterNot { it.dayOfWeek == dow }.toSet(),
        )
        save(next)
        return next
    }

    /** 撤销「每周X都不设」。 */
    fun unskipDow(dow: java.time.DayOfWeek): State {
        val cur = load()
        val next = cur.copy(skippedDows = cur.skippedDows - dow)
        save(next)
        return next
    }

    /** 手动加一条。 */
    fun addManual(at: LocalDateTime): State {
        val cur = load()
        val next = cur.copy(manual = (cur.manual + at).distinct().sorted())
        save(next)
        return next
    }

    /** 删掉一条手动。 */
    fun removeManual(at: LocalDateTime): State {
        val cur = load()
        val next = cur.copy(manual = cur.manual.filterNot { it == at })
        save(next)
        return next
    }

    /** 清掉过期的（昨天的 skip、已过去的手动）。 */
    fun prune(now: LocalDateTime = LocalDateTime.now()): State {
        val cur = load()
        val next = State(
            skipped = cur.skipped.filter { !it.isBefore(now.toLocalDate()) }.toSet(),
            // 星期几的关闭是「以后都不设」，不随时间过期
            skippedDows = cur.skippedDows,
            manual = cur.manual.filter { it.isAfter(now) },
        )
        if (next != cur) save(next)
        return next
    }
}
