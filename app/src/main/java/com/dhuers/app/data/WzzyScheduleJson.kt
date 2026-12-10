package com.dhuers.app.data

import com.dhuers.app.data.model.CachedSchedule
import org.json.JSONArray
import org.json.JSONObject

/**
 * 把本地 [CachedSchedule] 还原成桥接器 diff 所需的 JSON 格式。
 *
 * 为什么需要它：WzzyRepository.diffOnly 是在 Python 侧对比两份 JSON，
 * 而缓存里存的是 CourseBlock 对象，两边字段名不同（course vs name、week_day vs dayOfWeek），
 * 必须先转成 Python 认识的归一化格式再送过去。
 */
fun CachedSchedule.toJsonForDiff(): String {
    val arr = JSONArray()
    courses.forEach { c ->
        arr.put(
            JSONObject()
                .put("course", c.name)
                .put("place", c.place)
                .put("teacher", c.teacher)
                .put("campus", c.campus)
                .put("week_day", c.dayOfWeek)
                .put("section", if (c.startPeriod == c.endPeriod) {
                    "${c.startPeriod}"
                } else {
                    "${c.startPeriod}-${c.endPeriod}"
                })
                .put("weeks_arr", JSONArray(c.weeks))
                .put("weeks_text", c.weeksText)
                .put("class_name", c.className)
        )
    }
    return JSONObject()
        .put("courses", arr)
        .put("username", student.name)
        .put("term", "$xnm-$term")
        .toString()
}
