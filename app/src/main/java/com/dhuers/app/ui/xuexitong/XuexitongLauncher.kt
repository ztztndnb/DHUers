package com.dhuers.app.ui.xuexitong

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.dhuers.app.ui.theme.appBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier

/**
 * 学习通外跳的统一入口。
 *
 * 1.6.4 起改为**原生界面优先**：
 *  - 作业/考试：抓 HTML → 解析成 [com.dhuers.app.data.xuexitong.WorkDetail]
 *    → 用 [XuexitongWorkScreen] 重新排版。用户看不到学习通网页。
 *  - 原生解析彻底失败（页面改版、需要交互操作等）：退到内置 WebView，
 *    仍然是 App 内打开，不会跳到 via/UC 等外部浏览器。
 *
 * 关于 URL：真机抓到的通知附件链接形如
 *   https://mooc1-api.chaoxing.com/examApi/intoexamorwork
 *     ?taskrefId=58692847&courseId=266027991&classId=151768440&workOrExam=work&enc=...
 * 这是带签名的直达链接，原样请求即可。
 */
object XuexitongLauncher {

    /** 学习通通知中心（无具体作业时的落点） */
    private const val WEB_NOTICE = "https://notice.chaoxing.com/pc/notice/myNotice"

    /**
     * 我的作业列表兜底。
     *
     * 注意：旧版用的 /mooc-ans/work/list 已实测 404，这里换成通知中心，
     * 它在网页端始终有效，且列表本身就是作业入口。
     */
    private const val WEB_WORK_LIST = WEB_NOTICE

    data class Target(val url: String, val isWork: Boolean)

    /** 打开通知中心（无具体作业时用） */
    fun open(context: Context) {
        XuexitongWebActivity.start(context, WEB_NOTICE)
    }

    /**
     * 打开一条作业/考试。
     *
     * @param attachmentUrl 通知附件里带的链接（可能为空，或与作业无关）
     * @param courseId 课程 id
     * @param clazzId 班级 id
     * @param workId 作业 id
     * @param cookieJson 已保存的学习通 Cookie（原生抓取用）
     */
    fun openWork(
        context: Context,
        attachmentUrl: String = "",
        courseId: String = "",
        clazzId: String = "",
        workId: String = "",
        jobId: String = "",
        cookieJson: String = "",
    ) {
        val target = resolveWorkTarget(attachmentUrl, courseId, clazzId, workId, jobId)
        val finalUrl = target?.url ?: WEB_WORK_LIST
        android.util.Log.d(
            "XuexitongLaunch",
            "openWork attachment=$attachmentUrl course=$courseId clazz=$clazzId " +
                "work=$workId -> $finalUrl (native=${target != null})",
        )
        // 能拿到具体作业 → 走原生页；拿不到（只是通知中心）→ 内置 WebView
        if (target != null && cookieJson.isNotBlank()) {
            XuexitongWorkActivity.start(context, finalUrl, cookieJson)
        } else {
            XuexitongWebActivity.start(context, finalUrl)
        }
    }

    /** 纯逻辑：算出应打开的 URL（可单测，不碰 Context）。 */
    fun resolveWorkTarget(
        attachmentUrl: String,
        courseId: String,
        clazzId: String,
        workId: String,
        jobId: String = "",
    ): Target? {
        val direct = normalizeWorkUrl(attachmentUrl)
        if (direct != null) return Target(direct, isWork = true)

        val wId = workId.ifBlank { extractWorkId(attachmentUrl) }
        if (wId.isBlank()) return null

        val job = jobId.ifBlank { "work-$wId" }
        val params = buildList {
            add("api=1")
            add("workId=$wId")
            add("jobid=$job")
            add("originJobId=$job")
            add("needRedirect=true")
            add("skipHeader=true")
            if (courseId.isNotBlank()) add("courseid=$courseId")
            if (clazzId.isNotBlank()) add("clazzId=$clazzId")
            add("ut=s")
            add("mooc2=1")
        }
        return Target(
            "https://mooc1.chaoxing.com/mooc-ans/api/work?" + params.joinToString("&"),
            isWork = true,
        )
    }

    /**
     * 附件链接本身就是作业作答页时原样返回。
     *
     * 旧实现只认 mooc1.chaoxing.com，导致真实下发的
     * mooc1-api.chaoxing.com/examApi/intoexamorwork 全部被判无效而 404。
     */
    fun normalizeWorkUrl(raw: String): String? {
        val url = raw.trim()
        if (url.isEmpty()) return null
        if (!url.startsWith("http")) return null
        val lower = url.lowercase()

        if (!lower.contains("chaoxing.com")) return null

        val looksWork = "/work" in lower ||
            "/api/work" in lower ||
            "workid" in lower ||
            "/examapi/" in lower ||
            "taskrefid" in lower ||
            "intoexamorwork" in lower ||
            "workorexam" in lower ||
            "/notice/" in lower
        if (!looksWork) return null
        return url
    }

    /** 从 URL 里抽作业 id：兼容 workId= / workid= / work-123 / /work/123 */
    fun extractWorkId(text: String): String {
        if (text.isBlank()) return ""
        val patterns = listOf(
            Regex("""[?&](?:workId|workid)=(\d+)""", RegexOption.IGNORE_CASE),
            Regex("""work-(\d+)""", RegexOption.IGNORE_CASE),
            Regex("""/work/(\d+)""", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) {
            val m = p.find(text)
            if (m != null) return m.groupValues[1]
        }
        return ""
    }

    /** 从 URL 里抽指定查询参数（如 courseId / clazzid）。 */
    fun extractParam(text: String, name: String): String {
        if (text.isBlank()) return ""
        val m = Regex("""[?&]${Regex.escape(name)}=([^&#]+)""", RegexOption.IGNORE_CASE).find(text)
        return m?.groupValues?.get(1)?.takeIf { it.isNotBlank() && it != "null" } ?: ""
    }
}
