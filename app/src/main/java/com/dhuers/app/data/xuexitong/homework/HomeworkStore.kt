package com.dhuers.app.data.xuexitong.homework

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 作业快照的本地缓存。
 *
 * 只缓存「列表 + 汇总」，不缓存作答页 HTML —— HTML 体积大且带签名，
 * 存下来既占地方又容易过期误导人。作答页每次现拉，失败时给明确错误。
 *
 * 用 org.json 手写而不是 @Serializable：模型里含 `List<Pair<String,String>>`，
 * 序列化器对它支持不好，手写一份反而更省事、也更好排查。
 */
class HomeworkStore(context: Context) {

    private val prefs = context.getSharedPreferences("xxt_homework", Context.MODE_PRIVATE)

    fun saveSnapshot(snapshot: HomeworkSnapshot) {
        val root = JSONObject()
        root.put("fetchedAt", snapshot.fetchedAt)
        val summary = JSONObject()
            .put("courseCount", snapshot.summary.courseCount)
            .put("todoCount", snapshot.summary.todoCount)
            .put("todayCount", snapshot.summary.todayCount)
            .put("doneCount", snapshot.summary.doneCount)
            .put("expiredCount", snapshot.summary.expiredCount)
            .put("nearestMinutes", snapshot.summary.nearestMinutes)
        root.put("summary", summary)
        val arr = JSONArray()
        snapshot.items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("key", item.key)
                    .put("name", item.name)
                    .put("courseName", item.courseName)
                    .put("courseId", item.courseId)
                    .put("classId", item.classId)
                    .put("workId", item.workId)
                    .put("encTask", item.encTask)
                    .put("cpi", item.cpi)
                    .put("answerId", item.answerId)
                    .put("statusText", item.statusText)
                    .put("leftText", item.leftText)
                    .put("isDone", item.isDone)
                    .put("isClosed", item.isClosed)
                    .put("leftMinutes", item.leftMinutes)
                    .put("kind", item.kind.name)
                    .put("href", item.href),
            )
        }
        root.put("items", arr)
        prefs.edit().putString(KEY_SNAPSHOT, root.toString()).apply()
    }

    fun loadSnapshot(maxAgeMs: Long = TTL_MS): HomeworkSnapshot? {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val at = root.optLong("fetchedAt", 0L)
        if (at <= 0L) return null
        if (System.currentTimeMillis() - at > maxAgeMs) return null

        val summaryJson = root.optJSONObject("summary") ?: JSONObject()
        val summary = HomeworkSummary(
            courseCount = summaryJson.optInt("courseCount", 0),
            todoCount = summaryJson.optInt("todoCount", 0),
            todayCount = summaryJson.optInt("todayCount", 0),
            doneCount = summaryJson.optInt("doneCount", 0),
            expiredCount = summaryJson.optInt("expiredCount", 0),
            nearestMinutes = summaryJson.optInt("nearestMinutes", Int.MAX_VALUE),
        )
        val items = ArrayList<HomeworkItem>()
        val arr = root.optJSONArray("items") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            items += HomeworkItem(
                key = o.optString("key"),
                name = o.optString("name"),
                courseName = o.optString("courseName"),
                courseId = o.optString("courseId"),
                classId = o.optString("classId"),
                workId = o.optString("workId"),
                encTask = o.optString("encTask"),
                cpi = o.optString("cpi"),
                answerId = o.optString("answerId"),
                statusText = o.optString("statusText"),
                leftText = o.optString("leftText"),
                isDone = o.optBoolean("isDone"),
                isClosed = o.optBoolean("isClosed"),
                leftMinutes = o.optInt("leftMinutes", Int.MAX_VALUE),
                kind = runCatching { HomeworkKind.valueOf(o.optString("kind")) }
                    .getOrDefault(HomeworkKind.HOMEWORK),
                href = o.optString("href"),
            )
        }
        return HomeworkSnapshot(
            items = items,
            summary = summary,
            fetchedAt = at,
            fromCache = true,
        )
    }

    fun clear() = prefs.edit().remove(KEY_SNAPSHOT).apply()

    companion object {
        private const val KEY_SNAPSHOT = "snapshot_v1"

        /** 列表缓存 6 小时：作业状态变化不会比老师发新作业更快。 */
        const val TTL_MS = 6L * 60 * 60 * 1000
    }
}

/**
 * 一次刷新结果。
 *
 * [error] 不是 null 时 [items] 可能是上一次的缓存（[fromCache] = true），
 * UI 应当「显示旧数据 + 顶部提示」，而不是清空成白屏。
 */
data class HomeworkSnapshot(
    val items: List<HomeworkItem> = emptyList(),
    /** 命中 9010 时带出来的验证码挑战；UI 原地弹验证。 */
    val captcha: CaptchaChallenge? = null,
    val summary: HomeworkSummary = HomeworkSummary(),
    val error: HomeworkError = HomeworkError.NONE,
    val message: String = "",
    val detail: String = "",
    val fetchedAt: Long = 0L,
    val fromCache: Boolean = false,
) {
    val hasItems: Boolean get() = items.isNotEmpty()
}
