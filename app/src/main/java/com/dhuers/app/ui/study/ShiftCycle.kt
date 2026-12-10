package com.dhuers.app.ui.study

import java.time.LocalDate

/**
 * 家长的排班（人名已脱敏）。
 *
 * ★ 依据：天津大众污水站现场排班表 2026-11-30 ~ 2026-12-30
 *
 *   原始表里 A/B/D 三种班（A=白、B=夜），家里那行是这个节奏（6 天一轮）：
 *
 *     白  白  夜  夜  休  休
 *     ↑ 锚点：2026-12-03 是这一轮的第一个白班
 *
 *   拿表核过一遍：
 *     12/03 白、12/04 白、12/05 夜、12/06 夜、12/07 休、12/08 休
 *     12/09 白、12/10 白、12/11 夜 …
 *     往前推 11/30 落在周期第 4 天（夜）
 *
 * ★ 班次时间（表下方备注）
 *
 *   D 班 08:00–17:00 ｜ A(白) 08:00–20:00 ｜ B(夜) 20:00–次日 08:00
 *
 *   所以「能来接我」的是夜班和休：
 *     白班 08:00–20:00 整个人都在站里，接不了；
 *     夜班晚上 20:00 才上班，白天全天在家，可以接。
 *
 *   原来那套「白白夜夜休休」6 天周期已经作废，别再用它推。
 */
enum class ShiftKind(val label: String, val short: String) {
    WHITE("白班", "白"),
    NIGHT("夜班", "夜"),
    REST("休", "休"),
}

object ShiftCycle {

    /** 锚点：这一天是这一轮的第一个 A 班 */
    val ANCHOR: LocalDate = LocalDate.of(2026, 12, 3)
    private const val ANCHOR_INDEX = 0

    /** 一个周期 6 天 */
    const val PERIOD_DAYS = 6

    private val ORDER = listOf(
        ShiftKind.WHITE,
        ShiftKind.WHITE,
        ShiftKind.NIGHT,
        ShiftKind.NIGHT,
        ShiftKind.REST,
        ShiftKind.REST,
    )

    /** 某天属于哪个班次 */
    fun kindOf(date: LocalDate): ShiftKind {
        val diff = java.time.temporal.ChronoUnit.DAYS.between(ANCHOR, date)
        // 处理负数取模：Kotlin 的 % 对负数返回负值，必须先加一轮再取模
        val idx = (((diff + ANCHOR_INDEX) % PERIOD_DAYS) + PERIOD_DAYS) % PERIOD_DAYS
        return ORDER[idx.toInt()]
    }

    /**
     * 这一天是否「家长可以接」。
     *
     * B 班（20:00 才上班，白天在家）和休息日打勾；
     * A 班 08:00–20:00 全天在岗，接不了。
     */
    fun canPickUp(date: LocalDate): Boolean = when (kindOf(date)) {
        ShiftKind.WHITE -> false
        ShiftKind.NIGHT, ShiftKind.REST -> true
    }

    /** 手动标记的三种状态（长按日期切换） */
    fun hasShift(date: LocalDate): Boolean = true
}

/**
 * 单日的手动覆盖。
 *
 * 现实里排班不会永远精准：换班、临时请假、监护人来接都会打破「白白夜夜休休」。
 * 所以除了自动推算，还要允许主人手动改某一天。
 *
 * 两种覆盖：
 *   - [PickOverride.ForcePick]   强制可接送（自动算出来是上班，但实际能接）
 *   - [PickOverride.ForceNoPick] 强制不可接送（自动算出来能接，但实际不行）
 *
 * 用「覆盖表」而不是改整个周期：改周期会让前后所有月份一起漂移，
 * 而现实中通常只是某一天特殊。表里没有 = 跟随自动推算。
 */
enum class PickOverride { ForcePick, ForceNoPick }

/** 覆盖表：key 是 LocalDate，序列化时用 epochDay 更省事 */
typealias PickOverrideMap = Map<LocalDate, PickOverride>

