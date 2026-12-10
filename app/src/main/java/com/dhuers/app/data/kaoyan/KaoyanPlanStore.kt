package com.dhuers.app.data.kaoyan

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * 备考规划的一条任务。
 *
 * 与「便签」的区别：便签是随手记的碎片，任务是**有阶段归属、有完成状态**的。
 * 所以单独一张表，不和 study_notes.json 混。
 */
@Serializable
data class PlanTask(
    val id: String = UUID.randomUUID().toString(),
    /** 阶段序号，对应 [KaoyanPlan.stages] 的 stage */
    val stage: Int = 0,
    val title: String = "",
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** 目标院校（用户自己填的，不来自数据源） */
@Serializable
data class KaoyanTarget(
    val school: String = "",
    val major: String = "",
    /** 目标分数，0 表示未定 */
    val targetScore: Int = 0,
    /** 考试日期（默认按 12 月第 3 个周六推） */
    val examDate: String = "",
)

@Serializable
data class KaoyanPlanState(
    val tasks: List<PlanTask> = emptyList(),
    val target: KaoyanTarget = KaoyanTarget(),
)

/**
 * 备考阶段定义。
 *
 * 阶段划分按考研的实际节奏（12 月底初试）反推，不是随便切的：
 *   基础（3-6 月）→ 强化（7-9 月）→ 冲刺（10-11 月）→ 押题（12 月）
 * 每个阶段给几条**可勾选的硬任务**，而不是空泛口号 —— 空泛的东西没人会去勾。
 */
data class PlanStage(
    val index: Int,
    val name: String,
    val months: String,
    val goal: String,
    val defaultTasks: List<String>,
)

object KaoyanPlan {

    val stages: List<PlanStage> = listOf(
        PlanStage(
            0, "基础", "3 - 6 月",
            "把数学和英语的地基打完，专业课过完第一遍",
            listOf(
                "数学：教材过一遍，课后题做基础部分",
                "英语：核心词汇过 3 轮，长难句每天 2 句",
                "专业课：参考书通读一遍，做章节框架笔记",
                "确定目标院校与专业，核对考试科目",
            ),
        ),
        PlanStage(
            1, "强化", "7 - 9 月",
            "数学进强化、英语转真题、专业课背第一遍",
            listOf(
                "数学：强化课 + 习题册，一章一测",
                "英语：近 15 年真题阅读精做，逐句翻译",
                "政治：马原、史纲过一遍，配套选择题",
                "专业课：第二遍 + 背诵第一轮",
            ),
        ),
        PlanStage(
            2, "冲刺", "10 - 11 月",
            "真题成套掐时间、政治大题开始背、专业课默写",
            listOf(
                "数学：真题成套做，限时 3 小时",
                "英语：真题二刷 + 作文模板成型",
                "政治：选择题刷完，开始背大题",
                "专业课：默写框架，查漏补缺",
                "完成网上报名与缴费，确认报考点",
            ),
        ),
        PlanStage(
            3, "押题", "12 月",
            "保持手感、背押题、调作息",
            listOf(
                "数学：错题本重做，保持每天一套小题",
                "英语：作文默写到能背，真题只看错题",
                "政治：押题卷选择题 + 大题背诵",
                "专业课：全书过最后一遍",
                "打印准考证，确认考场，调整作息到考试时段",
            ),
        ),
    )

    /** 按今天推算当前应该处在哪个阶段；不在任何阶段内则返回 -1（未开始/已结束） */
    fun currentStage(today: LocalDate, examDate: LocalDate): Int {
        // 以考试日为终点往前推：4 个月=冲刺起，6 个月=强化起，9 个月=基础起
        val daysLeft = ChronoUnit.DAYS.between(today, examDate)
        return when {
            daysLeft < 0 -> -1
            daysLeft <= 30 -> 3      // 最后一个月
            daysLeft <= 90 -> 2      // 三个月内
            daysLeft <= 180 -> 1     // 半年内
            else -> 0
        }
    }

    /** 默认考试日：12 月第 3 个周六（与六级同规则，CET 与考研都在 12 月下旬的周六） */
    fun defaultExamDate(today: LocalDate = LocalDate.now()): LocalDate {
        fun thirdSat(y: Int, m: Int): LocalDate {
            var d = LocalDate.of(y, m, 1)
            while (d.dayOfWeek.value != 6) d = d.plusDays(1)
            return d.plusWeeks(2)
        }
        val thisYear = thirdSat(today.year, 12)
        return if (!thisYear.isBefore(today)) thisYear else thirdSat(today.year + 1, 12)
    }
}

/**
 * 备考规划的本地存储。
 *
 * 首次打开时把四个阶段的默认任务**播种**进去（每个阶段的任务都预置好），
 * 这样用户进来就有东西可勾，而不是面对一片空白自己想。
 * 播种只做一次：之后用户删掉的任务不会被重新塞回来。
 */
class KaoyanPlanStore(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "kaoyan_plan.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val ser = KaoyanPlanState.serializer()

    fun load(): KaoyanPlanState {
        val state = runCatching {
            if (!file.exists()) return@runCatching KaoyanPlanState()
            json.decodeFromString(ser, file.readText())
        }.getOrDefault(KaoyanPlanState())

        // 空则播种默认任务
        if (state.tasks.isEmpty()) {
            val seeded = KaoyanPlanState(
                tasks = KaoyanPlan.stages.flatMap { st ->
                    st.defaultTasks.map { t -> PlanTask(stage = st.index, title = t) }
                },
                target = state.target,
            )
            save(seeded)
            return seeded
        }
        return state
    }

    fun save(state: KaoyanPlanState) {
        runCatching { file.writeText(json.encodeToString(ser, state)) }
    }

    fun setDone(id: String, done: Boolean) {
        val s = load()
        save(s.copy(tasks = s.tasks.map { if (it.id == id) it.copy(done = done) else it }))
    }

    fun addTask(stage: Int, title: String) {
        val s = load()
        save(s.copy(tasks = s.tasks + PlanTask(stage = stage, title = title)))
    }

    fun deleteTask(id: String) {
        val s = load()
        save(s.copy(tasks = s.tasks.filterNot { it.id == id }))
    }

    fun setTarget(target: KaoyanTarget) {
        val s = load()
        save(s.copy(target = target))
    }

    /** 某阶段进度：已完成 / 总数 */
    fun stageProgress(state: KaoyanPlanState, stage: Int): Pair<Int, Int> {
        val list = state.tasks.filter { it.stage == stage }
        return list.count { it.done } to list.size
    }
}
