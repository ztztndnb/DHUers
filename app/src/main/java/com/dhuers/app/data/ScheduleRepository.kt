package com.dhuers.app.data

import android.content.Context
import com.dhuers.app.data.dhu.DhuRepository
import com.dhuers.app.data.dhu.DhuResult
import com.dhuers.app.data.local.CourseChangeStore
import com.dhuers.app.data.local.ScheduleCache
import com.dhuers.app.data.local.SettingsStore
import com.dhuers.app.data.model.CachedSchedule
import com.dhuers.app.data.model.ChangeType
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.CourseChange
import com.dhuers.app.data.model.mergeContiguousCourses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 课表仓库：通过东华大学纯 Kotlin 教务仓库（[DhuRepository]）同步课表，
 * 完成异动检测并写入本地缓存。
 */
class ScheduleRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val cache: ScheduleCache,
    private val changes: CourseChangeStore,
    private val dhu: DhuRepository? = null,
) {
    sealed interface SyncOutcome {
        data class Success(val schedule: CachedSchedule) : SyncOutcome
        data class Failure(val message: String) : SyncOutcome
        /** 东华 CAS 教务会话失效或尚未登录，需要拉起应用内 WebView 重新认证 */
        data object NeedsWebLogin : SyncOutcome
    }

    /**
     * 同步课表。onLog：阶段性进度日志（供登录后的获取进度页展示）。
     */
    suspend fun sync(
        requested: TermSpec? = null,
        onLog: (String) -> Unit = {},
    ): SyncOutcome = withContext(Dispatchers.IO) {
        val s = settings.first()
        syncDhu(requested, s.baseUrl, onLog)
    }

    private suspend fun syncDhu(
        requested: TermSpec?,
        baseUrl: String,
        onLog: (String) -> Unit,
    ): SyncOutcome {
        return try {
            val repo = dhu ?: DhuRepository(context, settings)
            when (val result = repo.fetchSchedule(requested, onLog)) {
                is DhuResult.NeedsLogin -> SyncOutcome.NeedsWebLogin
                is DhuResult.Error -> SyncOutcome.Failure(result.message)
                is DhuResult.Ok -> {
                    val schedule = result.data.schedule.copy(baseUrl = baseUrl)
                    if (schedule.courses.isEmpty()) {
                        return SyncOutcome.Failure("该学期暂无课表数据，已保留上次成功获取的课程")
                    }
                    onLog("检测课程异动并写入缓存…")
                    val now = System.currentTimeMillis()
                    val target = TermSpec(schedule.xnm, schedule.term)
                    val oldCached = cache.load(target)
                    val detected = if (oldCached != null &&
                        oldCached.xnm == schedule.xnm && oldCached.term == schedule.term &&
                        oldCached.courses.isNotEmpty()
                    ) {
                        diffSchedule(oldCached, schedule, now)
                    } else {
                        emptyList()
                    }
                    val isLatest = cache.save(schedule)
                    if (isLatest) {
                        changes.save(detected)
                        settings.setLastSync(schedule.xnm, schedule.term, now)
                    }
                    onLog("完成：共 ${schedule.courses.size} 门课程")
                    SyncOutcome.Success(schedule)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncOutcome.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 课程异动对比：按课名匹配，检测 新增 / 取消 / 调整（上课时间或教室变化） */
    private fun diffSchedule(old: CachedSchedule, new: CachedSchedule, now: Long): List<CourseChange> {
        fun key(c: CourseBlock) = Triple(c.dayOfWeek, c.startPeriod, c.endPeriod)
        // 对比前先连堂合并，否则升级后第一次同步会把「1-1 + 2-2」判成「2-2 被取消」
        val oldByName = old.courses.mergeContiguousCourses().groupBy { it.name }
        val newByName = new.courses.mergeContiguousCourses().groupBy { it.name }
        val out = mutableListOf<CourseChange>()
        fun dowName(d: Int) = "周${"一二三四五六日"[d - 1]}"
        fun CourseBlock.slotDesc() = "${dowName(dayOfWeek)} $startPeriod-${endPeriod}节 / ${place.ifBlank { "待定" }}"

        for ((name, newList) in newByName) {
            val oldList = oldByName[name]
            when {
                oldList == null -> out += CourseChange(
                    type = ChangeType.ADDED, course = name,
                    detail = "新增 ${newList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
                oldList.map { key(it) to it.place }.toSet() !=
                    newList.map { key(it) to it.place }.toSet() -> {
                    val o = oldList.minByOrNull { it.startPeriod }!!
                    val n = newList.minByOrNull { it.startPeriod }!!
                    out += CourseChange(
                        type = ChangeType.CHANGED, course = name,
                        detail = "${o.slotDesc()} → ${n.slotDesc()}",
                        detectedAt = now,
                    )
                }
            }
        }
        for ((name, oldList) in oldByName) {
            if (name !in newByName) {
                out += CourseChange(
                    type = ChangeType.REMOVED, course = name,
                    detail = "取消 ${oldList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
            }
        }
        // 排序：调整 > 新增 > 取消，同类按课名
        val order = mapOf(ChangeType.CHANGED to 0, ChangeType.ADDED to 1, ChangeType.REMOVED to 2)
        return out.sortedWith(compareBy({ order[it.type] ?: 3 }, { it.course }))
    }
}
